package ing.ovenl.toast.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.*
import org.junit.Assert.*

class BackupRulesTest {
    @Test fun merged_manifest_has_only_local_signature_permission_and_both_exclusion_rules() {
        val file=File("build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml")
        val doc=DocumentBuilderFactory.newInstance().apply { isNamespaceAware=true }.newDocumentBuilder().parse(file)
        val ns="http://schemas.android.com/apk/res/android"
        val app=doc.getElementsByTagName("application").item(0) as org.w3c.dom.Element
        assertEquals("false",app.getAttributeNS(ns,"allowBackup"))
        assertEquals("@xml/backup_rules",app.getAttributeNS(ns,"fullBackupContent"))
        assertEquals("@xml/data_extraction_rules",app.getAttributeNS(ns,"dataExtractionRules"))
        assertEquals(0,doc.getElementsByTagName("service").length)
        val permissions=doc.getElementsByTagName("uses-permission")
        assertEquals(listOf("ing.ovenl.toast.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"),(0 until permissions.length).map { (permissions.item(it) as org.w3c.dom.Element).getAttributeNS(ns,"name") })
    }
    @Test fun source_manifest_and_both_backup_generations_exclude_all_app_content() {
        val manifest=File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertTrue(manifest.contains("android:icon="))
        assertFalse(manifest.contains("uses-permission"))
        val domains=setOf("root","file","database","sharedpref","external","device_root","device_file","device_database","device_sharedpref")
        for(name in listOf("backup_rules","data_extraction_rules")) {
            val doc=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$name.xml"))
            val sections=if(name=="backup_rules") listOf(doc.documentElement) else listOf("cloud-backup","device-transfer").map { doc.getElementsByTagName(it).item(0) as org.w3c.dom.Element }
            for(section in sections) {
                val excludes=section.getElementsByTagName("exclude")
                assertEquals(domains,(0 until excludes.length).map { val e=excludes.item(it) as org.w3c.dom.Element; assertEquals(".",e.getAttribute("path")); e.getAttribute("domain") }.toSet())
            }
        }
    }
}
