package dev.kosuke.routeline

import dev.kosuke.routeline.support.Strings
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** The `<string>` entries of one resource folder, unescaped the way Android reads them. */
fun resourceTexts(folder: String): Map<String, String> {
    val file = sequenceOf(
        File("src/main/res/$folder/strings.xml"),
        File("app/src/main/res/$folder/strings.xml"),
    ).first { it.isFile }
    val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
    return (0 until nodes.length).associate { index ->
        val node = nodes.item(index)
        node.attributes.getNamedItem("name").nodeValue to unescape(node.textContent)
    }
}

/** [Strings] backed by the real resource files, so tests check what riders actually read. */
fun resourceStrings(folder: String = "values"): Strings {
    val texts = resourceTexts(folder)
    val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    return Strings { id, args -> String.format(Locale.US, texts.getValue(names.getValue(id)), *args) }
}

private fun unescape(raw: String): String =
    Regex("""\\u([0-9A-Fa-f]{4})|\\(.)""").replace(raw) { match ->
        match.groups[1]?.value?.toInt(16)?.toChar()?.toString()
            ?: when (val escaped = match.groupValues[2]) {
                "n" -> "\n"
                "t" -> "\t"
                else -> escaped
            }
    }
