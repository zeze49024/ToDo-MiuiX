package cn.local.todo

import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner
import cn.local.todo.i18n.*

/** Existing regression fixtures were authored in Chinese. Keep that explicit;
 * language tests switch all four choices and restore this fixture locale. */
class TodoTestRunner: AndroidJUnitRunner() {
    private var original=AppLanguage.SYSTEM
    override fun onStart() {
        val initial=androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("qaLanguage")
        runOnMainSync {original=Localizer.choice;Localizer.select(AppLanguage.entries.firstOrNull {it.tag==initial}?:AppLanguage.SIMPLIFIED)}
        super.onStart()
    }
    override fun finish(resultCode: Int,results: Bundle?) {
        runCatching {runOnMainSync {Localizer.select(original)}}
        super.finish(resultCode,results)
    }
}
