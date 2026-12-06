package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ScopedMediaFolderGrantsTest {
    private val pkg = "ai.droidcommand.app"
    private val debug = "ai.droidcommand.app.debug"
    private val pin = "aa".repeat(32)
    private val otherPin = "bb".repeat(32)
    private val policy = CallerPolicy(certPins = mapOf(pkg to setOf(pin, otherPin), debug to setOf(pin)))
    private val caller = decide(pkg, pin)
    private val scope = Scope("bot-1", "conversation-1")
    private val tree = "owner-picked-tree"
    private val browse = Use.BROWSE_METADATA
    private var now = 100L
    private var readable = true
    private val registry = ScopedMediaFolderGrants<String>({ now }) { it == tree && readable }

    private fun decide(packageName: String, cert: String) =
        policy.evaluate(CallerIdentity(42, listOf(packageName), mapOf(packageName to listOf(cert))))

    private fun issue(ttlMs: Long = 10): UUID =
        requireNotNull(registry.registerPickedTree(caller, scope, setOf(browse), tree, ttlMs))

    @Test fun exactCallerBotConversationAndPurposeAreAllRequired() {
        val id = issue()
        assertEquals(tree, registry.resolve(id, caller, scope, browse))
        assertNull(registry.resolve(id, decide(pkg, otherPin), scope, browse))
        assertNull(registry.resolve(id, decide(debug, pin), scope, browse))
        assertNull(registry.resolve(id, caller, scope.copy(botId = "bot-2"), browse))
        assertNull(registry.resolve(id, caller, scope.copy(conversationId = "conversation-2"), browse))
        assertNull(registry.resolve(id, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT))
        assertNull(registry.resolve(UUID(0, 0), caller, scope, browse))
    }

    @Test fun anObservedCertificateIsNotAPin() {
        val unpinned = CallerPolicy().evaluate(CallerIdentity(42, listOf(pkg), mapOf(pkg to listOf(pin))))
        assertTrue(unpinned.allowed)
        assertNull(registry.registerPickedTree(unpinned, scope, setOf(browse), tree, 10))
        assertNull(registry.resolve(issue(), unpinned, scope, browse))
    }

    @Test fun rejectsUnreadableTreeEmptyUsesAndInvalidLifetime() {
        assertNull(registry.registerPickedTree(caller, scope, setOf(browse), "other-tree", 10))
        assertNull(registry.registerPickedTree(caller, scope, emptySet(), tree, 10))
        assertNull(registry.registerPickedTree(caller, scope, setOf(browse), tree, 0))
        assertNull(registry.registerPickedTree(caller, scope, setOf(browse), tree, Long.MAX_VALUE))
    }

    @Test fun expiryRevocationAndLostAndroidPermissionDoNotReviveGrants() {
        val expiring = issue()
        val revoked = issue(1_000)
        val losesPermission = issue(1_000)
        val sameTreeDifferentGrant = issue(1_000)
        assertTrue(registry.revoke(revoked))
        assertFalse(registry.revoke(revoked))
        assertEquals(tree, registry.resolve(sameTreeDifferentGrant, caller, scope, browse))
        now += 9
        assertEquals(tree, registry.resolve(expiring, caller, scope, browse))
        now++
        assertNull(registry.resolve(expiring, caller, scope, browse))
        assertNull(registry.resolve(revoked, caller, scope, browse))
        readable = false
        assertNull(registry.resolve(losesPermission, caller, scope, browse))
        readable = true
        assertNull(registry.resolve(losesPermission, caller, scope, browse))
    }

    @Test fun freshRegistryFailsClosedAfterProcessRestart() {
        val restarted = ScopedMediaFolderGrants<String>({ now }) { true }
        assertNull(restarted.resolve(issue(), caller, scope, browse))
    }
}
