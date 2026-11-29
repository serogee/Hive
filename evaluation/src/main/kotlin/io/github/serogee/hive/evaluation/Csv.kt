package io.github.serogee.hive.evaluation

import java.io.File

/** Comma-separated files that Excel, Word, and the report read. */
object Csv {
    /** Where the accuracy tests leave their rows for the report: build/evaluation in this module. */
    val accuracyDirectory: File = File(System.getProperty("hive.evaluation.accuracyDir") ?: "build/evaluation")

    fun write(file: File, header: List<String>, rows: List<List<Any?>>) {
        file.parentFile?.mkdirs()
        val text = (listOf(header) + rows.map { row -> row.map { it?.toString().orEmpty() } })
            .joinToString("\n", postfix = "\n") { row -> row.joinToString(",") { cell(it) } }
        file.writeText(text, Charsets.UTF_8)
    }

    /** The rows of an accuracy test, by its [name], such as import. */
    fun writeAccuracy(name: String, header: List<String>, rows: List<List<Any?>>) = write(File(accuracyDirectory, "$name.csv"), header, rows)

    /** Reads a file that [write] made. The first row is the header. */
    fun read(file: File): List<Map<String, String>> {
        val rows = parse(file.readText(Charsets.UTF_8))
        if (rows.isEmpty()) return emptyList()
        val header = rows.first()
        return rows.drop(1).filter { it.any(String::isNotEmpty) }.map { row -> header.indices.associate { header[it] to row.getOrElse(it) { "" } } }
    }

    private fun cell(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"${value.replace("\"", "\"\"")}\"" else value

    private fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    cell.append('"')
                    i++
                }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> {
                    row += cell.toString()
                    cell.clear()
                }
                !quoted && c == '\n' -> {
                    row += cell.toString()
                    cell.clear()
                    rows += row
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row += cell.toString()
            rows += row
        }
        return rows
    }
}
