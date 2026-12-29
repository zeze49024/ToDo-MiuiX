package cn.local.todo.data

import androidx.sqlite.db.SimpleSQLiteQuery

/** Filters always run in SQLite before LIMIT. This index is local, not sync data. */
data class TaskFilter(
    val text: String="", val state: String="", val category: String="", val priority: Int=-1,
    val tag: String="", val repeating: Boolean=false, val date: String="全部日期",
    val today: String="", val now: Long=0, val sort: String="截止时间", val history: Boolean=false,
    val pinnedFirst: Boolean=true, val from: String="", val through: String=""
) {
    fun sql(limit: Int?=null, count: Boolean=false): SimpleSQLiteQuery {
        val args=mutableListOf<Any>()
        val where=mutableListOf("o.state != 'DELETED'")
        fun condition(sql: String, vararg values: Any) { where+=sql;args.addAll(values) }
        if(history) where+="o.state IN ('COMPLETED','SKIPPED')"
        else if(state.isNotBlank()) condition("o.state=?",state)
        if(text.isNotBlank()) condition("instr(o.search,?)>0",text.trim().lowercase())
        if(category.isNotBlank()) condition("o.category=?",category)
        if(priority>=0) condition("o.priority=?",priority)
        if(tag.isNotBlank()) condition("instr(f.tags,?)>0",tagToken(tag))
        if(repeating) where+="f.repeating=1"
        when(date) {
            "今天" -> condition("o.date=?",today)
            "今天及逾期" -> condition("(o.date=? OR (o.state='OPEN' AND o.due<?))",today,now)
            "逾期" -> condition("o.state='OPEN' AND o.due<?",now)
            "未安排" -> where+="o.due IS NULL"
        }
        if(from.isNotBlank() && through.isNotBlank()) {
            condition("f.scheduled=1 AND o.date>=? AND COALESCE(f.startDate,o.date)<=?",from,through)
        }
        val order=buildList {
            if(pinnedFirst && !history) add("CASE WHEN o.pinned=1 AND o.state='OPEN' THEN 0 ELSE 1 END")
            if(history) add("o.ended DESC") else when(sort) {
                "优先级" -> add("o.priority DESC")
                "创建时间" -> add("o.created DESC")
                else -> { add("o.due IS NULL");add("o.due");add("o.created") }
            }
            add("o.id") // Stable order for equal timestamps across page boundaries.
        }.joinToString(",")
        var sql="SELECT ${if(count) "COUNT(*)" else "o.*"} FROM occurrences o LEFT JOIN occurrence_filter f ON f.occurrenceId=o.id WHERE ${where.joinToString(" AND ")}"
        if(!count) { sql+=" ORDER BY $order";if(limit!=null) { sql+=" LIMIT ?";args+=limit } }
        return SimpleSQLiteQuery(sql,args.toTypedArray())
    }
}

/** Hex encoding avoids collisions for quotes, brackets, wildcard characters and delimiters. */
fun tagToken(tag: String)="|"+tag.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it.toInt() and 255) }+"|"
