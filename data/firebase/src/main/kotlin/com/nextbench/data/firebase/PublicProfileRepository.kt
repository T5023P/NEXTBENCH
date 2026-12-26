package com.nextbench.data.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctionsException
import com.nextbench.data.model.Post
import com.nextbench.data.model.Product
import com.nextbench.data.model.UserData
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

data class PublicProfileContent(
    val user: UserData?,
    val listings: List<Product>,
    val posts: List<Post>,
    val stats: PublicProfileStats = PublicProfileStats(),
)

data class PublicProfileStats(
    val followersCount: Int? = null,
    val followingCount: Int? = null,
    val followers: List<UserData> = emptyList(),
    val following: List<UserData> = emptyList(),
    val mutuals: List<UserData> = emptyList(),
    val mutualCount: Int = 0,
    val isFollowing: Boolean = false,
    val isFollowedBy: Boolean = false,
)

@Singleton
class PublicProfileRepository @Inject constructor(
    private val authProvider: Provider<FirebaseAuth>,
    private val refsProvider: Provider<FirestoreRefs>,
    private val functionsProvider: Provider<NbFunctions>,
) {
    private val auth get() = authProvider.get()
    private val refs get() = refsProvider.get()
    private val functions get() = functionsProvider.get()

    suspend fun load(userId: String): Result<PublicProfileContent> = runCatching {
        ensureConfigured()
        val viewerId = requireNotNull(auth.currentUser?.uid) { "Sign in to view profiles." }
        require(userId.isNotBlank()) { "Missing profile id." }
        val content = functions.getPublicProfileContent(userId).toPublicProfileContent()
        if (content.user == null) content else content.copy(stats = loadStats(userId, viewerId))
    }

    suspend fun resolveUsername(username: String): Result<String?> = runCatching {
        ensureConfigured()
        requireNotNull(auth.currentUser?.uid) { "Sign in to view profiles." }
        val normalized = username.trim().removePrefix("@").lowercase()
        require(normalized.isNotBlank()) { "Missing username." }
        functions.searchPublicUsers(mapOf("query" to "@$normalized", "limit" to 1))
            .firstOrNull { result -> result["username"]?.toString()?.equals(normalized, ignoreCase = true) == true }
            ?.get("id")
            ?.toString()
            ?.takeIf(String::isNotBlank)
    }

    private fun ensureConfigured() {
        if (!BuildConfig.FIREBASE_CONFIGURED) throw PublicProfileConfigurationException()
    }

    private fun requireAuthenticated(uid: String) {
        require(uid.isNotBlank() && auth.currentUser?.uid == uid) { "Your session expired. Sign in and try again." }
    }

    private suspend fun hasBlockRelationship(firstId: String, secondId: String): Boolean =
        refs.blocks.document("${firstId}_$secondId").get(Source.SERVER).await().exists() ||
            refs.blocks.document("${secondId}_$firstId").get(Source.SERVER).await().exists()

    private suspend fun loadStats(targetId: String, viewerId: String): PublicProfileStats =
        loadProfileStats(
            primary = { functions.getAndroidPublicProfileStats(targetId).toPublicProfileStats() },
            fallback = {
                requireAuthenticated(viewerId)
                check(viewerId == targetId || !hasBlockRelationship(viewerId, targetId))
                // Match the website's useFollowCounts. Cached queries can be partial or empty.
                coroutineScope {
                    val incoming = async { refs.follows.whereEqualTo("followingId", targetId).get(Source.SERVER).await() }
                    val outgoing = async { refs.follows.whereEqualTo("followerId", targetId).get(Source.SERVER).await() }
                    val followers = incoming.await().documents.map { it.getString("followerId") }
                    val following = outgoing.await().documents.map { it.getString("followingId") }
                    val followerPreview = async { publicMembers(followers) }
                    val followingPreview = async { publicMembers(following) }
                    profileRelationships(viewerId, followers, following).copy(
                        followers = followerPreview.await(),
                        following = followingPreview.await(),
                    )
                }
            },
        )

    private suspend fun publicMembers(ids: List<String?>): List<UserData> {
        val preview = ids.asSequence().filterNotNull().filter(String::isNotBlank).distinct().take(50).toList()
        if (preview.isEmpty()) return emptyList()
        return optionalProfileData { functions.getPublicUsers(preview).mapNotNull(Map<String, Any?>::toPublicUser) }.orEmpty()
    }

    suspend fun toggleFollow(targetId: String, viewer: UserData): Result<Boolean> = runCatching {
        ensureConfigured()
        requireAuthenticated(viewer.uid)
        require(targetId.isNotBlank() && targetId != viewer.uid) { "This profile cannot be followed." }
        require(!hasBlockRelationship(viewer.uid, targetId)) { "You cannot follow this member." }

        val existing = refs.follows
            .whereEqualTo("followerId", viewer.uid)
            .whereEqualTo("followingId", targetId)
            .get()
            .await()
        if (!existing.isEmpty) {
            val batch = refs.follows.firestore.batch()
            existing.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            false
        } else {
            refs.follows.document().set(
                mapOf(
                    "followerId" to viewer.uid,
                    "followingId" to targetId,
                    "createdAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            runCatching {
                functions.createNotification(
                    mapOf(
                        "userId" to targetId,
                        "type" to "new_message",
                        "title" to "New follower",
                        "message" to "${viewer.name.ifBlank { "Someone" }} started following you.",
                        "link" to "/profile/${viewer.uid}",
                    ),
                )
            }
            true
        }
    }

    suspend fun updateFollowersOnly(uid: String, enabled: Boolean): Result<Unit> = runCatching {
        ensureConfigured()
        requireAuthenticated(uid)
        refs.user(uid).update("chatPrivacy.followersOnly", enabled).await()
    }

}

internal suspend fun loadProfileStats(
    primary: suspend () -> PublicProfileStats,
    fallback: suspend () -> PublicProfileStats,
): PublicProfileStats {
    try {
        val stats = primary()
        if (stats.followersCount != null && stats.followingCount != null) return stats
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        // A rejected request must never fall through to a different read path.
        val code = (error as? FirebaseFunctionsException)?.code?.name ?: error.message
        if (code !in setOf("INTERNAL", "NOT_FOUND", "UNIMPLEMENTED", "UNAVAILABLE", "DEADLINE_EXCEEDED")) {
            return PublicProfileStats()
        }
    }
    return optionalProfileData(fallback) ?: PublicProfileStats()
}

private suspend fun <T> optionalProfileData(load: suspend () -> T): T? = try {
    load()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

internal fun profileRelationships(
    viewerId: String,
    incoming: List<String?>,
    outgoing: List<String?>,
): PublicProfileStats = PublicProfileStats(
    followersCount = incoming.size,
    followingCount = outgoing.size,
    isFollowing = viewerId in incoming,
    isFollowedBy = viewerId in outgoing,
)

internal fun Map<String, Any?>.toPublicProfileContent(): PublicProfileContent = PublicProfileContent(
    user = this["user"].asStringMap().toPublicUser(),
    listings = mapList("products").mapNotNull(Map<String, Any?>::toProduct),
    posts = mapList("posts").mapNotNull(Map<String, Any?>::toPost),
)

internal fun Map<String, Any?>.toPublicProfileStats(): PublicProfileStats = PublicProfileStats(
    followersCount = number("followersCount"),
    followingCount = number("followingCount"),
    followers = mapList("followers").mapNotNull(Map<String, Any?>::toPublicUser),
    following = mapList("following").mapNotNull(Map<String, Any?>::toPublicUser),
    mutuals = mapList("mutuals").mapNotNull(Map<String, Any?>::toPublicUser),
    mutualCount = number("mutualCount") ?: 0,
    isFollowing = this["isFollowing"] as? Boolean ?: false,
    isFollowedBy = this["isFollowedBy"] as? Boolean ?: false,
)

internal fun Map<String, Any?>.toPublicUser(): UserData? {
    val uid = string("id")
    if (uid.isBlank()) return null
    return UserData(
        uid = uid,
        name = string("name"),
        username = nullableString("username"),
        school = string("school"),
        city = string("city"),
        about = nullableString("about"),
        profilePicture = nullableString("profilePicture"),
        coverPhoto = nullableString("coverPhoto"),
        verified = this["verified"] as? Boolean ?: false,
        reputation = (this["reputation"] as? Number)?.toDouble() ?: 0.0,
        accountType = string("accountType", "student"),
        orgName = nullableString("orgName"),
    )
}

private fun Map<String, Any?>.string(key: String, fallback: String = ""): String =
    get(key)?.toString()?.takeUnless { it == "null" } ?: fallback

private fun Map<String, Any?>.nullableString(key: String): String? =
    get(key)?.toString()?.takeUnless { it == "null" || it.isBlank() }

private fun Map<String, Any?>.number(key: String): Int? = (get(key) as? Number)?.toInt()

private class PublicProfileConfigurationException : IllegalStateException(
    "Firebase is not configured for this build. Add app/google-services.json and rebuild.",
)
