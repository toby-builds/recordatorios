package de.jeanlucmakiola.agendula.data.tasks

/**
 * A [ColumnReader] over a Map of column values, such as the series columns a
 * tick records, read with the same mappers as a cursor. Tests use it too.
 */
class MapColumnReader(private val values: Map<String, Any?>) : ColumnReader {
    override fun getLong(name: String): Long? = (values[name] as? Number)?.toLong()
    override fun getInt(name: String): Int? = (values[name] as? Number)?.toInt()
    override fun getString(name: String): String? = values[name] as? String
    override fun getBoolean(name: String): Boolean = ((values[name] as? Number)?.toInt() ?: 0) != 0
}
