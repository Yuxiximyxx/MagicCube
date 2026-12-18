package io.github.yuxiximyxx.honortoolbox.split9010

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yuxiximyxx.honortoolbox.HelpSwitchRow
import io.github.yuxiximyxx.honortoolbox.RestartScopeAction
import io.github.yuxiximyxx.honortoolbox.SectionTitle
import io.github.yuxiximyxx.honortoolbox.SubpageScaffold
import top.yukonga.miuix.kmp.basic.Card

/**
 * 「90:10 分屏」设置子页（v1.18.0 随独立版 HonorSplit9010
 * v0.3.0 合入）：总开关 + 露边图标 + 诊断日志三项，说明
 * 收进标题旁 ?（规范第 5 节）；改动经
 * [Split9010Config.writeMirror] 写镜像偏好 + stamp 下发
 * SystemUI 侧现读。总开关在系统页分屏组行尾与本页首行
 * 是同一开关、同一镜像，不重复计数。
 */
@Composable
fun Split9010Screen(onBack: () -> Unit, bottomInset: Dp) {
    val context = LocalContext.current
    var cfg by remember { mutableStateOf(Split9010Config.readMirror(context)) }

    fun save(next: Split9010Config.Cfg) {
        cfg = next
        Split9010Config.writeMirror(context, next)
    }

    SubpageScaffold(
        title = "90:10 分屏",
        onBack = onBack,
        actions = {
            // 顶栏重启钮（与锁屏岛子页同口径）：作用域仅
            // 系统界面，走 restart.txt 令牌重启。开关全关时
            // 启动期零 hook，重新打开靠重启系统界面装回。
            RestartScopeAction(
                hosts = listOf("com.android.systemui"),
                label = "系统界面",
            )
        },
    ) { topPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = topPadding),
        ) {
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp + bottomInset),
            ) {
                SectionTitle(
                    text = "分屏",
                    insideMargin = PaddingValues(start = 4.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpSwitchRow(
                        title = "启用 90:10 分屏",
                        help = "解锁系统内置的 90:10 / 10:90 分屏档位：拖动分屏线吸附到 90:10，点按 10% 露边互换主次，旋转保持档位。装本版后请停用独立版 HonorSplit9010，避免两边重复解锁；开关全关后需重启系统界面才会重新装载",
                        checked = cfg.enabled,
                        onCheckedChange = { save(cfg.copy(enabled = it)) },
                    )
                    HelpSwitchRow(
                        title = "露边显示应用图标",
                        help = "开：90:10 时 10% 露边上显示被压住应用的图标；关：露边只显示应用画面",
                        checked = cfg.showPeekIcon,
                        onCheckedChange = { save(cfg.copy(showPeekIcon = it)) },
                    )
                    HelpSwitchRow(
                        title = "诊断日志",
                        help = "把分屏门控与熔断事件写进系统日志，排查问题时再开；平时关着不影响功能",
                        checked = cfg.diagLog,
                        onCheckedChange = { save(cfg.copy(diagLog = it)) },
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
