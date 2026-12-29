package cn.local.todo.data

import cn.local.todo.i18n.tr

import kotlinx.serialization.Serializable

/** Stable IDs are stored in settings and backups; names may change independently. */
@Serializable
enum class AppLogo(private val sourceTitle: String) {
    A("勾选清单"), B("折角便签"), C("提醒铃"), D("日历勾选"), E("轻盈完成");
    val title get()=tr(sourceTitle)

    fun componentClass(packageName: String) = "$packageName.launcher.Logo$name"
}
