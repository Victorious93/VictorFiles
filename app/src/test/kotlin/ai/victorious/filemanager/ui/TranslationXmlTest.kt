package ai.victorious.filemanager.ui

class TranslationXmlTest {
    @org.junit.Test fun parse() {
        val xml = """<resources><string name="a">A &amp; B</string><string name="b" translatable="false">skip</string></resources>"""
        check(TranslationXml.read(xml) == mapOf("a" to "A & B"))
    }
    @org.junit.Test fun reject() {
        for (body in listOf("<string name='a'><b>bold</b></string>", "<string name='x'>one</string><string name='x'>two</string>", "<string name='a'>a&#10;b</string>"))
            check(runCatching { TranslationXml.read("<resources>$body</resources>") }.isFailure)
        check(runCatching { TranslationXml.read("<!DOCTYPE resources><resources/>") }.isFailure)
    }
    @org.junit.Test fun placeholders() {
        check(TranslationXml.compatible("%1\$s %2\$d","%2\$d %1\$s"))
        check(!TranslationXml.compatible("%s %d","%d %s"))
        check(!TranslationXml.compatible("%s","hello"))
    }
}
