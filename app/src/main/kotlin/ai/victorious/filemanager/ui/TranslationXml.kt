package ai.victorious.filemanager.ui

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Node
import org.xml.sax.InputSource

internal object TranslationXml {
    fun read(xml: String): Map<String, String> {
        require(xml.length in 1..500000 && !xml.contains("<!DOCTYPE", true)) { "Use plain strings XML without a DTD (500k characters maximum)" }
        val root = DocumentBuilderFactory.newInstance().apply {
            isExpandEntityReferences = false
            isValidating = false
        }.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> error("External references unsupported") }
        }.parse(InputSource(StringReader(xml))).documentElement
        require(root.tagName == "resources") { "Expected <resources>" }
        val result = linkedMapOf<String, String>()
        for (i in 0 until root.childNodes.length) {
            val node = root.childNodes.item(i)
            if (node.nodeType == Node.COMMENT_NODE || (node.nodeType == Node.TEXT_NODE && node.nodeValue.isBlank())) continue
            require(node is org.w3c.dom.Element && node.tagName == "string") { "Only plain <string> entries supported" }
            if (node.getAttribute("translatable") == "false") continue
            val name = node.getAttribute("name")
            require(name.isNotBlank() && name.none { it.isWhitespace() } && name !in result) { "Missing or duplicate key: $name" }
            for (j in 0 until node.childNodes.length) {
                val kind = node.childNodes.item(j).nodeType
                require(kind == Node.TEXT_NODE || kind == Node.CDATA_SECTION_NODE) { "Styled text unsupported: $name" }
            }
            val value = node.textContent
            require(value.isNotBlank() && value == value.trim() && value.none { it in "\t\r\n\u0000" }) { "Expected a single plain line for $name" }
            result[name] = value
        }
        require(result.isNotEmpty()) { "No translatable strings" }
        return result
    }

    private val token = Regex("""%(?:[0-9]+\$)?[-#+ 0,(<]*[0-9]*(?:\.[0-9]+)?[tT]?[a-zA-Z%]""")
    fun compatible(source: String, translation: String): Boolean {
        fun tokens(s: String) = token.findAll(s).map { it.value }.toList()
        val a = tokens(source)
        val b = tokens(translation)
        return if (a.all { '$' in it }) a.sorted() == b.sorted() else a == b
    }
}
