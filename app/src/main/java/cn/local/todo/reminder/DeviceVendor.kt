package cn.local.todo.reminder

import cn.local.todo.i18n.tr

import java.util.Locale

enum class DeviceVendor(private val sourceLabel: String,val system: String) {
    XIAOMI("小米 / Redmi / POCO","HyperOS / MIUI"), OPPO("OPPO","ColorOS"),
    VIVO("vivo / iQOO","OriginOS / Funtouch OS"), HONOR("荣耀","MagicOS"),
    ONEPLUS("一加","ColorOS / OxygenOS"), REALME("realme","realme UI"), OTHER("其他品牌","Android");
    val label get()=tr(sourceLabel)
    val steps: List<Pair<String,String>> get() = when(this) {
        XIAOMI -> listOf(tr("自启动与后台运行") to tr("在设置中搜索“自启动”，允许待办自启动；在应用电池设置中按需选择无限制。"),
            tr("后台弹出与锁屏显示") to tr("在应用权限或其他权限中检查后台弹出界面、锁屏显示；强提醒还需检查显示在其他应用上层。"),
            tr("最近任务") to tr("如提醒仍受后台清理影响，可在最近任务中锁定待办。"))
        VIVO -> listOf(tr("自启动") to tr("在设置中搜索“自启动”，或进入应用与权限、权限管理，允许待办自启动。"),
            tr("后台耗电管理") to tr("在电池设置中查找后台耗电管理 / 后台高耗电，允许待办继续在后台运行。"),
            tr("通知与后台显示") to tr("在应用通知设置中检查提醒分类、锁屏与悬浮通知；强提醒检查后台弹出或悬浮窗设置。"))
        HONOR -> listOf(tr("应用启动管理") to tr("在设置中搜索“应用启动管理”，将待办改为手动管理，检查允许自启动、关联启动和后台活动。"),
            tr("电池与最近任务") to tr("检查后台限制；需要时在多任务界面锁定待办。"),
            tr("通知与显示") to tr("检查提醒分类、锁屏与横幅通知；强提醒检查显示在其他应用上层。"))
        OPPO,ONEPLUS,REALME -> listOf(tr("自启动与关联启动") to tr("在设置中搜索“自启动”或“应用启动”，在当前系统提供的应用管理选项中允许待办运行。"),
            tr("应用电池管理") to tr("从应用详情查找电池使用或耗电管理，按实际菜单允许后台活动；检查自动优化是否限制提醒。"),
            tr("通知与后台显示") to tr("检查提醒分类、锁屏与横幅通知；强提醒检查悬浮窗及后台弹出选项（如系统提供）。"))
        OTHER -> listOf(tr("后台运行") to tr("从应用详情进入电池或后台活动设置，检查是否限制待办运行。"),
            tr("通知与显示") to tr("检查提醒分类、锁屏及弹出通知；强提醒检查特殊显示权限。"))
    }
    companion object {
        fun detect(manufacturer: String,brand: String): DeviceVendor {
            fun match(value: String): DeviceVendor? = when(value.trim().lowercase(Locale.ROOT)) {
                "xiaomi","redmi","poco" -> XIAOMI; "oppo" -> OPPO; "vivo","iqoo" -> VIVO
                "honor" -> HONOR; "oneplus","one plus" -> ONEPLUS; "realme" -> REALME; else -> null
            }
            return match(brand) ?: match(manufacturer) ?: OTHER
        }
    }
}
