package app.bilume.core.player.media3

import android.net.Uri
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3DashManifestStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val xml = """
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
          <Period id="0" />
        </MPD>
    """.trimIndent()

    @Test
    fun `raw mpd xml is written to cache key file`() {
        val directory = tempFolder.newFolder("manifests")
        val store = Media3DashManifestStore(directory)

        val uri = store.resolveUri("\uFEFF  $xml  ", "abc123")

        val expected = File(directory, "abc123.mpd")
        assertTrue(expected.isFile)
        assertEquals(xml, expected.readText())
        assertEquals(Uri.fromFile(expected), uri)
        assertEquals(listOf("abc123.mpd"), directory.list()?.toList())
    }

    @Test
    fun `rewriting same manifest keeps single file and no temp files`() {
        val directory = tempFolder.newFolder("manifests")
        val store = Media3DashManifestStore(directory)

        store.resolveUri(xml, "same-key")
        store.resolveUri(xml, "same-key")

        assertEquals(listOf("same-key.mpd"), directory.list()?.toList())
        assertEquals(xml, File(directory, "same-key.mpd").readText())
    }

    @Test
    fun `unsafe cache key is replaced with hash inside directory`() {
        val root = tempFolder.newFolder("root")
        val directory = File(root, "manifests").apply { mkdirs() }
        val store = Media3DashManifestStore(directory)

        val uri = store.resolveUri(xml, "../../evil")

        val written = File(requireNotNull(uri.path))
        assertEquals(directory.canonicalFile, requireNotNull(written.parentFile).canonicalFile)
        assertTrue(written.name.matches(Regex("[0-9a-f]{24}\\.mpd")))
        assertFalse(File(root.parentFile, "evil.mpd").exists())
        assertEquals(xml, written.readText())
        assertEquals(listOf(written.name), directory.list()?.toList())
    }

    @Test
    fun `http uri is passed through without writing files`() {
        val directory = tempFolder.newFolder("manifests")
        val store = Media3DashManifestStore(directory)
        val url = "https://example.com/path/manifest.mpd?token=abc"

        val uri = store.resolveUri(url, "remote-key")

        assertEquals(Uri.parse(url), uri)
        assertTrue(directory.list().isNullOrEmpty())
    }

    @Test
    fun `plain file path without scheme resolves to file uri`() {
        val directory = tempFolder.newFolder("manifests")
        val store = Media3DashManifestStore(directory)
        val local = File(directory, "local.mpd").apply { writeText(xml) }

        val uri = store.resolveUri(local.absolutePath, "local-key")

        assertEquals(Uri.fromFile(local), uri)
    }

    @Test
    fun `blank manifest is rejected`() {
        val directory = tempFolder.newFolder("manifests")
        val store = Media3DashManifestStore(directory)

        assertThrows(IllegalArgumentException::class.java) {
            store.resolveUri(" \n\uFEFF ", "blank")
        }
    }

    @Test
    fun `inspect defers raw mpd disk write until write is called`() {
        val directory = File(tempFolder.root, "deferred-manifests")
        val store = Media3DashManifestStore(directory)

        val target = store.inspect("\uFEFF  $xml  ", "deferred-key")

        assertTrue(target is Media3DashManifestStore.Target.WriteFile)
        assertFalse(directory.exists())
        val uri = store.write(target as Media3DashManifestStore.Target.WriteFile)
        val expected = File(directory, "deferred-key.mpd")
        assertTrue(expected.isFile)
        assertEquals(xml, expected.readText())
        assertEquals(Uri.fromFile(expected), uri)
    }

    @Test
    fun `inspect remote uri is ready without touching disk`() {
        val directory = File(tempFolder.root, "remote-manifests")
        val store = Media3DashManifestStore(directory)
        val url = "https://example.com/manifest.mpd"

        val target = store.inspect(url, "remote")

        assertEquals(Media3DashManifestStore.Target.Ready(Uri.parse(url)), target)
        assertFalse(directory.exists())
    }
}
