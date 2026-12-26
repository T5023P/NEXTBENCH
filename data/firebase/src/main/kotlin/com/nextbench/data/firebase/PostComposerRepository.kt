package com.nextbench.data.firebase

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.functions.FirebaseFunctionsException
import com.nextbench.data.model.UNSPECIFIED_SCHOOL
import com.nextbench.data.model.UserData
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class NewPostDraft(
    val type: String,
    val title: String,
    val content: String,
    val privacy: String,
    val anonymous: Boolean,
    val images: List<File> = emptyList(),
)

data class PostUploadProgress(
    val completed: Int,
    val total: Int,
    val label: String,
) {
    val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total
}

/**
 * What the server stored.
 *
 * `approved` means the post is live; `pending` means it is queued for review (media posts always
 * are, because the backend cannot inspect an image). The client never decides this.
 */
data class PublishedPost(val id: String, val approved: Boolean)

internal const val PostStatusPending = "pending"
internal const val PostStatusApproved = "approved"

@Singleton
class PostComposerRepository @Inject constructor(
    private val authProvider: Provider<FirebaseAuth>,
    private val refsProvider: Provider<FirestoreRefs>,
    private val functionsProvider: Provider<NbFunctions>,
    private val uploader: CloudinaryUploader,
    private val feedRefreshSignal: FeedRefreshSignal,
) {
    private val auth get() = authProvider.get()
    private val refs get() = refsProvider.get()
    private val functions get() = functionsProvider.get()

    suspend fun publish(
        user: UserData,
        draft: NewPostDraft,
        onProgress: suspend (PostUploadProgress) -> Unit = {},
    ): Result<PublishedPost> = runCatching {
        ensureConfigured()
        requireAuthenticated(user.uid)
        validateDraft(user, draft)

        val imageUploads = mutableListOf<CloudinaryResult>()
        draft.images.forEachIndexed { index, file ->
            onProgress(PostUploadProgress(index, draft.images.size, "Uploading image ${index + 1} of ${draft.images.size}"))
            val upload = withContext(Dispatchers.IO) {
                uploader.upload(file, "nextbench/posts/${user.uid}", CloudinaryResourceType.Image)
            }
            imageUploads += upload
            onProgress(PostUploadProgress(index + 1, draft.images.size, "Uploading image ${index + 1} of ${draft.images.size}"))
        }

        val anonymous = draft.type == PostType.Confession.raw && draft.anonymous
        val submission = postSubmissionPayload(
            user = user,
            draft = draft,
            uploads = imageUploads,
            anonymous = anonymous,
        )

        // The server decides moderation. A missing callable can only queue a pending post.
        val published = try {
            submitWithPostSession(
                checkSession = { requireAuthenticated(user.uid) },
                refresh = {
                    val current = auth.currentUser?.takeIf { it.uid == user.uid }
                        ?: error(PostSessionExpired)
                    try {
                        check(!current.getIdToken(true).await().token.isNullOrBlank()) { PostSessionExpired }
                    } catch (invalid: FirebaseAuthInvalidUserException) {
                        throw IllegalStateException(PostSessionExpired, invalid)
                    }
                },
                submit = { functions.submitPost(submission) },
            )
        } catch (error: FirebaseFunctionsException) {
            // An ambiguous server error could follow a successful write. Never create a second post.
            if (!isPostCallableMissing(error.code.name)) throw error
            requireAuthenticated(user.uid)
            val postRef = refs.posts.document()
            postRef.set(
                newPostPayload(
                    user = user,
                    draft = draft,
                    uploads = imageUploads,
                    anonymous = anonymous,
                ),
            ).await()
            PublishedPost(id = postRef.id, approved = false)
        }

        // The feed is callable-backed rather than listener-backed, so it has to be told that the
        // first page is stale. Fired only after the write succeeded.
        feedRefreshSignal.notifyContentPublished()
        published
    }

    private fun requireAuthenticated(uid: String) {
        require(uid.isNotBlank() && auth.currentUser?.uid == uid) { PostSessionExpired }
    }

    private fun ensureConfigured() {
        if (!BuildConfig.FIREBASE_CONFIGURED) throw PostComposerConfigurationException()
    }

    companion object {
        const val MaxImages = 4
        const val MaxTitleLength = 200
        const val MaxContentLength = 5_000

        internal fun validateDraft(user: UserData, draft: NewPostDraft) {
            require(draft.type in PostType.entries.map(PostType::raw)) { "Choose a valid post type." }
            require(draft.privacy in PostPrivacy.entries.map(PostPrivacy::raw)) { "Choose a valid privacy setting." }
            require(draft.title.trim().length <= MaxTitleLength) { "Titles can be up to $MaxTitleLength characters." }
            require(draft.content.trim().length <= MaxContentLength) { "Posts can be up to $MaxContentLength characters." }
            require(draft.title.isNotBlank() || draft.content.isNotBlank() || draft.images.isNotEmpty()) {
                "Add a title, message, or image before publishing."
            }
            require(draft.images.size <= MaxImages) { "You can attach up to $MaxImages images." }
            if (draft.type == PostType.Confession.raw && draft.anonymous) {
                require(!user.anonymousPersonaName.isNullOrBlank()) { "Set an anonymous persona before posting anonymously." }
            }
            require(draft.images.all { it.isFile && it.length() > 0L }) { "One of the selected images is unavailable." }
        }
    }
}

private const val PostSessionExpired = "Your session expired. Sign in and try again."

internal fun isPostCallableMissing(code: String): Boolean = code == "NOT_FOUND" || code == "UNIMPLEMENTED"

/** Retry only an explicit authentication rejection, retaining the already uploaded media. */
internal suspend fun submitWithPostSession(
    checkSession: () -> Unit,
    refresh: suspend () -> Unit,
    submit: suspend () -> PublishedPost,
): PublishedPost {
    var refreshed = false
    while (true) {
        // The account may have changed during a slow upload or token refresh.
        checkSession()
        try {
            return submit()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val code = (error as? FirebaseFunctionsException)?.code?.name ?: error.message
            if (code != "UNAUTHENTICATED") throw error
            checkSession()
            if (refreshed) throw PostServiceUnavailableException(error)
            refresh()
            refreshed = true
        }
    }
}

class PostServiceUnavailableException internal constructor(cause: Throwable) :
    IllegalStateException("The posting service rejected a refreshed session.", cause)

enum class PostType(val raw: String, val label: String, val description: String) {
    Info("info", "School info", "Useful updates for your campus"),
    Notes("notes", "Notes", "Share study material and explainers"),
    Event("event", "Event", "Let people know what is happening"),
    Confession("confession", "Anonymous", "Say what you need to say privately"),
    Others("others", "Something else", "Start a conversation"),
}

enum class PostPrivacy(val raw: String, val label: String) {
    Public("public", "Everyone"),
    Private("private", "Friends only"),
}

/**
 * The payload sent to the `submitPost` callable.
 *
 * It deliberately contains no `status` and no author identity: both are owned by the backend. That
 * is the property the contract test asserts.
 */
internal fun postSubmissionPayload(
    user: UserData,
    draft: NewPostDraft,
    uploads: List<CloudinaryResult>,
    anonymous: Boolean = draft.type == PostType.Confession.raw && draft.anonymous,
): Map<String, Any?> = buildMap {
    put("title", draft.title.trim())
    put("content", draft.content.trim())
    put("type", draft.type)
    put("privacy", draft.privacy)
    put("isAnonymous", anonymous)
    put("personaName", if (anonymous) user.anonymousPersonaName else null)
    put("city", user.city)
    put("imageUrls", uploads.map(CloudinaryResult::url))
    put("imageWidth", uploads.firstOrNull()?.width)
    put("imageHeight", uploads.firstOrNull()?.height)
    put(
        "imagesDetailed",
        uploads.map { upload -> mapOf("url" to upload.url, "w" to upload.width, "h" to upload.height) },
    )
}

/**
 * The document written only when `submitPost` is not deployed.
 *
 * `status` is always `pending`: an unapproved client must never be able to write `approved`.
 */
internal fun newPostPayload(
    user: UserData,
    draft: NewPostDraft,
    uploads: List<CloudinaryResult>,
    anonymous: Boolean = draft.type == PostType.Confession.raw && draft.anonymous,
): Map<String, Any?> {
    val imageUrls = uploads.map(CloudinaryResult::url)
    val imageDetails = uploads.map { upload ->
        mapOf("url" to upload.url, "w" to upload.width, "h" to upload.height)
    }
    return buildMap {
        put("title", draft.title.trim())
        put("content", draft.content.trim())
        put("type", draft.type)
        put("isAnonymous", anonymous)
        put("personaName", if (anonymous) user.anonymousPersonaName?.takeIf(String::isNotBlank) else null)
        put("reactionsCount", if (draft.type == PostType.Confession.raw) emptyMap<String, Int>() else null)
        put("city", user.city.ifBlank { null })
        put("school", user.school.trim().ifBlank { UNSPECIFIED_SCHOOL })
        put("authorId", user.uid)
        put("authorName", if (anonymous) user.anonymousPersonaName?.takeIf(String::isNotBlank) ?: "Anonymous" else user.name.ifBlank { "Student" })
        put("authorProfilePicture", if (anonymous) null else user.profilePicture)
        put("status", PostStatusPending)
        put("privacy", draft.privacy)
        put("imageUrls", imageUrls)
        put("imageWidth", uploads.firstOrNull()?.width)
        put("imageHeight", uploads.firstOrNull()?.height)
        put("imagesDetailed", imageDetails)
        put("upvotesCount", 0)
        put("downvotesCount", 0)
        put("repliesCount", 0)
        put("createdAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }
}

private class PostComposerConfigurationException : IllegalStateException(
    "Firebase is not configured for this build. Add app/google-services.json and rebuild.",
)
