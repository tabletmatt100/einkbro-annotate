package info.plateaukao.einkbro.annotation

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class PassthroughSiteStoreTest {

    private class FakeSharedPreferences : SharedPreferences {
        private val data = HashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            val stored = data[key] as? Set<String> ?: return defValues
            // Return unmodifiable view to catch accidental in-place mutation.
            return Collections.unmodifiableSet(stored)
        }

        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.let { HashSet(it) }
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals.add(key) }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                data.putAll(pending)
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test
    fun normalizeSiteKeyHandlesDomainsAndPaths() {
        assertEquals("excalidraw.com", PassthroughSiteMatcher.normalizeSiteKey("excalidraw.com"))
        assertEquals("excalidraw.com", PassthroughSiteMatcher.normalizeSiteKey("  https://Excalidraw.COM/board?id=1#top  "))
        assertEquals("tabletmatt100.github.io", PassthroughSiteMatcher.normalizeSiteKey("tabletmatt100.github.io/ml-notes"))
        assertEquals("example.com", PassthroughSiteMatcher.normalizeSiteKey("http://example.com:80/page"))
        assertEquals("example.com", PassthroughSiteMatcher.normalizeSiteKey("https://example.com:443/page"))
        assertEquals("example.com", PassthroughSiteMatcher.normalizeSiteKey("https://example.com/a b?q=hello world"))
    }

    @Test
    fun normalizeSiteKeyPreservesNonDefaultPorts() {
        assertEquals("localhost:3000", PassthroughSiteMatcher.normalizeSiteKey("localhost:3000"))
        assertEquals("localhost:8080", PassthroughSiteMatcher.normalizeSiteKey("http://LOCALHOST:8080/canvas"))
        assertEquals("127.0.0.1:8080", PassthroughSiteMatcher.normalizeSiteKey("127.0.0.1:8080"))
        assertEquals("127.0.0.1:8080", PassthroughSiteMatcher.normalizeSiteKey("http://127.0.0.1:8080/index.html"))
        assertEquals("[::1]:8080", PassthroughSiteMatcher.normalizeSiteKey("http://[::1]:8080/app"))
    }

    @Test
    fun normalizeSiteKeyRejectsBlankAndInvalidInputs() {
        assertNull(PassthroughSiteMatcher.normalizeSiteKey(""))
        assertNull(PassthroughSiteMatcher.normalizeSiteKey("   "))
        assertNull(PassthroughSiteMatcher.normalizeSiteKey("about:blank"))
        assertNull(PassthroughSiteMatcher.normalizeSiteKey("javascript:void(0)"))
        assertNull(PassthroughSiteMatcher.normalizeSiteKey("file:///sdcard/notes.html"))
        assertNull(PassthroughSiteMatcher.normalizeSiteKey("https://"))
        assertNull(PassthroughSiteMatcher.normalizeSiteKey("not a valid host"))
    }

    @Test
    fun matchesExactHostHostPortAndHostOnlyWildcardPort() {
        val configured = setOf("excalidraw.com", "localhost:8080", "127.0.0.1")

        assertTrue(PassthroughSiteMatcher.matches("https://excalidraw.com/#room=123", configured))
        assertTrue(PassthroughSiteMatcher.matches("https://EXCALIDRAW.COM:443/app", configured))
        assertTrue(PassthroughSiteMatcher.matches("http://localhost:8080/editor", configured))
        assertFalse(PassthroughSiteMatcher.matches("http://localhost:3000/editor", configured))

        // Host-only key matches any port on that host
        assertTrue(PassthroughSiteMatcher.matches("http://127.0.0.1:9000/draw", configured))
        assertTrue(PassthroughSiteMatcher.matches("http://127.0.0.1/draw", configured))

        // Non-matching hosts and blank/null URLs
        assertFalse(PassthroughSiteMatcher.matches("https://sub.excalidraw.com", configured))
        assertFalse(PassthroughSiteMatcher.matches("https://example.com", configured))
        assertFalse(PassthroughSiteMatcher.matches(null, configured))
        assertFalse(PassthroughSiteMatcher.matches("   ", configured))
        assertFalse(PassthroughSiteMatcher.matches("https://excalidraw.com", emptySet()))
    }

    @Test
    fun storeCrudAndToggleWorkWithoutMutatingPrefsSet() {
        val store = PassthroughSiteStore(FakeSharedPreferences())

        assertEquals(emptyList<String>(), store.getSites())
        assertFalse(store.addSite("   "))
        assertFalse(store.addSite("about:blank"))

        assertTrue(store.addSite("https://Excalidraw.com/board"))
        assertFalse(store.addSite("excalidraw.com")) // already present
        assertTrue(store.addSite("127.0.0.1:8080"))
        assertTrue(store.addSite("localhost"))

        assertEquals(
            listOf("127.0.0.1:8080", "excalidraw.com", "localhost"),
            store.getSites(),
        )

        assertTrue(store.isPassthroughSite("https://excalidraw.com/foo"))
        assertTrue(store.isPassthroughSite("http://localhost:5173/app"))
        assertTrue(store.isPassthroughSite("http://127.0.0.1:8080/app"))
        assertFalse(store.isPassthroughSite("http://127.0.0.1:9999/app"))

        // Toggling localhost:5173 when host-only "localhost" is configured removes "localhost"
        assertFalse(store.toggleSite("http://localhost:5173/app"))
        assertFalse(store.isPassthroughSite("http://localhost:5173/app"))
        assertEquals(listOf("127.0.0.1:8080", "excalidraw.com"), store.getSites())

        // Toggling again adds the specific site key localhost:5173
        assertTrue(store.toggleSite("http://localhost:5173/app"))
        assertTrue(store.isPassthroughSite("http://localhost:5173/app"))
        assertFalse(store.isPassthroughSite("http://localhost:3000/app"))

        assertTrue(store.removeSite("excalidraw.com"))
        assertFalse(store.removeSite("excalidraw.com"))
        assertEquals(listOf("127.0.0.1:8080", "localhost:5173"), store.getSites())
    }
}
