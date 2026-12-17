package io.github.yuxiximyxx.honortoolbox.lockisland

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
 * 「锁屏岛」设置子页（v1.17.0 随独立版 HonorLockIsland
 * v0.6.0 合入）：独立版四项开关原样搬入，说明收进标题旁
 * ?（规范第 5 节）；改动经 [LockIslandConfig.writeMirror]
 * 写镜像偏好 + stamp 下发 SystemUI / 主题编辑侧现读。
 * 总开关在系统页锁屏组行尾与本页首行是同一开关、同一
 * 镜像，不重复计数。
 */
@Composable
fun LockIslandScreen(onBack: () -> Unit, bottomInset: Dp) {
    val context = LocalContext.current
    var cfg by remember { mutableStateOf(LockIslandConfig.readMirror(context)) }

    fun save(next: LockIslandConfig.Cfg) {
        cfg = next
        LockIslandConfig.writeMirror(context, next)
    }

    SubpageScaffold(
        title = "锁屏岛",
        onBack = onBack,
        actions = {
            // 顶栏重启钮（小乐 2026-12-17 点名）：锁屏岛两个
            // 作用域一并重启——系统界面走 restart.txt 令牌、
            // 主题编辑走 root 强停，与首页重启组同口径。
            RestartScopeAction(
                hosts = listOf(
                    "com.android.systemui",
                    "com.hihonor.wallpapereditor",
                ),
                label = "系统界面与主题编辑",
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
                    text = "锁屏岛",
                    insideMargin = PaddingValues(start = 4.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpSwitchRow(
                        title = "启用锁屏岛",
                        help = "锁屏通知收纳到底部胶囊，左右滑动切换多条，点按展开原厂通知。作用域勾选系统界面后强停一次生效；装本版后请停用独立版锁屏岛，避免双岛叠加",
                        checked = cfg.enabled,
                        onCheckedChange = { save(cfg.copy(enabled = it)) },
                    )
                    HelpSwitchRow(
                        title = "隐藏原锁屏通知列表",
                        help = "开：收起态仅显示锁屏岛，点按展开原列表；关：原列表与岛并存（回退）",
                        checked = cfg.hideOriginal,
                        onCheckedChange = { save(cfg.copy(hideOriginal = it)) },
                    )
                    HelpSwitchRow(
                        title = "音乐优先占岛",
                        help = "展示优先级：音乐通知 > 实况通知 > 普通通知；点击音乐封面直达荣耀音乐锁屏",
                        checked = cfg.musicPriority,
                        onCheckedChange = { save(cfg.copy(musicPriority = it)) },
                    )
                    HelpSwitchRow(
                        title = "关闭锁屏指纹避让",
                        help = "开：统一解除锁屏通知、锁屏时钟位置与主题锁屏编辑器（需在 LSPosed 勾选「主题编辑」作用域）的指纹避让，不影响屏下指纹解锁；关：恢复系统默认",
                        checked = cfg.disableFingerprintAvoidance,
                        onCheckedChange = { save(cfg.copy(disableFingerprintAvoidance = it)) },
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
