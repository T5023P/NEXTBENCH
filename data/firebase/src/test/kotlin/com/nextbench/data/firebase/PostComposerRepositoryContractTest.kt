package com.nextbench.data.firebase

import com.nextbench.data.model.UserData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PostComposerRepositoryContractTest {
    @Test
    fun `an expired token is refreshed once before retrying the same post`() = runTest {
        var sends = 0
        var refreshes = 0
        val result = submitWithPostSession({}, { refreshes++ }) {
            if (++sends == 1) error("UNAUTHENTICATED")
            PublishedPost("post-1", approved = false)
        }
        assertEquals(1, refreshes)
        assertEquals(2, sends)
        assertEquals(PublishedPost("post-1", approved = false), result)
    }

    @Test
    fun `a rejected fresh session is reported as a posting outage`() = runTest {
        var sends = 0
        val failure = runCatching {
            submitWithPostSession({}, {}) { sends++; error("UNAUTHENTICATED") }
        }.exceptionOrNull()
        assertTrue(failure is PostServiceUnavailableException)
        assertEquals(2, sends)
    }

    @Test
    fun `a changed account cannot publish someone else's draft after refresh`() = runTest {
        var current = "owner"
        var sends = 0
        val failure = runCatching {
            submitWithPostSession({ check(current == "owner") }, { current = "different" }) {
                sends++
                error("UNAUTHENTICATED")
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(1, sends)
    }

    @Test
    fun `permission failures and ambiguous writes are never retried`() = runTest {
        for (code in listOf("PERMISSION_DENIED", "INTERNAL", "DEADLINE_EXCEEDED")) {
            var sends = 0
            val failure = runCatching {
                submitWithPostSession({}, { throw AssertionError("Unexpected refresh") }) {
                    sends++
                    error(code)
                }
            }.exceptionOrNull()
            assertEquals(code, failure?.message)
            assertEquals(1, sends)
        }
    }

    private val user = UserData(
        uid = "student-1",
        name = "Maya Singh",
        school = "Next School",
        city = "Lucknow",
        profilePicture = "https://cdn/avatar.jpg",
        anonymousPersonaName = "Late Night Notes",
        verified = true,
    )

    @Test
    fun `public post payload preserves shared schema and media metadata`() {
        val payload = newPostPayload(
            user = user,
            draft = NewPostDraft(
                type = PostType.Notes.raw,
                title = "  Exam notes  ",
                content = "  A concise guide  ",
                privacy = PostPrivacy.Public.raw,
                anonymous = false,
            ),
            uploads = listOf(CloudinaryResult("https://cdn/notes.jpg", "posts/notes", 1200, 900, "jpg")),
        )

        assertEquals("Exam notes", payload["title"])
        assertEquals("A concise guide", payload["content"])
        assertEquals("notes", payload["type"])
        assertEquals("public", payload["privacy"])
        assertEquals("student-1", payload["authorId"])
        assertEquals("Maya Singh", payload["authorName"])
        assertEquals("https://cdn/avatar.jpg", payload["authorProfilePicture"])
        assertFalse(payload["isAnonymous"] as Boolean)
        assertEquals(listOf("https://cdn/notes.jpg"), payload["imageUrls"])
        assertEquals(1200, payload["imageWidth"])
        assertEquals(900, payload["imageHeight"])
        assertEquals(0, payload["upvotesCount"])
        assertEquals(0, payload["downvotesCount"])
        assertEquals(0, payload["repliesCount"])
        assertTrue(payload.containsKey("createdAt"))
        assertTrue(payload.containsKey("updatedAt"))
    }

    @Test
    fun `anonymous confession redacts profile identity and keeps persona`() {
        val payload = newPostPayload(
            user = user,
            draft = NewPostDraft(
                type = PostType.Confession.raw,
                title = "A thought",
                content = "Something honest",
                privacy = PostPrivacy.Private.raw,
                anonymous = true,
            ),
            uploads = emptyList(),
        )

        assertTrue(payload["isAnonymous"] as Boolean)
        assertEquals("Late Night Notes", payload["personaName"])
        assertEquals("Late Night Notes", payload["authorName"])
        assertNull(payload["authorProfilePicture"])
        assertEquals(emptyMap<String, Int>(), payload["reactionsCount"])
        assertEquals("private", payload["privacy"])
    }
}
