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
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card

/**
 * 「锁屏岛」设置子页（v1.17.0 随独立版 HonorLockIsland
 * v0.6.0 合入，v1.19.2 随 v0.7.0 加沉浸实况窗组）：
 * 独立版开关原样搬入，说明收进标题旁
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
            // 顶栏重启钮（小乐 2026-12-17 点名，v1.17.7 落地）：
            // 锁屏岛作用域一并重启——系统界面走 restart.txt
            // 令牌、其余走 root 强停，与首页重启组同口径。
            // v1.19.2 随 v0.7.0 扩到录音机/高德/百度新作用域。
            RestartScopeAction(
                hosts = listOf(
                    "com.android.systemui",
                    "com.hihonor.wallpapereditor",
                    "com.hihonor.soundrecorder",
                    "com.autonavi.minimap",
                    "com.baidu.BaiduMap",
                ),
                label = "系统界面与锁屏岛作用域",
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
                        help = "锁屏通知收纳到底部胶囊，左右滑动切换多条；点按实况/音乐展开沉浸大卡，单条普通通知直达，聚合卡点按展开原厂通知。作用域勾选系统界面后强停一次生效；装本版后请停用独立版锁屏岛，避免双岛叠加",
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
                SectionTitle(
                    text = "沉浸实况窗与外观",
                    insideMargin = PaddingValues(start = 4.dp),
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    HelpSwitchRow(
                        title = "锁屏沉浸实况窗",
                        help = "点按实况/音乐胶囊水滴展开为居中大卡：外卖配送、手电筒调光、热点速率、免打扰、时钟倒计时、录音波形（需勾选录音机作用域）与外部实况通道；下滑收回胶囊",
                        checked = cfg.liveWindowEnabled,
                        onCheckedChange = { save(cfg.copy(liveWindowEnabled = it)) },
                    )
                    HelpSwitchRow(
                        title = "锁屏沉浸导航（高德 / 百度）",
                        help = "导航大卡内投屏地图。需在 LSPosed 勾选高德地图或百度地图作用域并重启对应应用；默认关闭，按需开启",
                        checked = cfg.immersiveNaviEnabled,
                        onCheckedChange = { save(cfg.copy(immersiveNaviEnabled = it)) },
                    )
                    BasicComponent(
                        title = "胶囊边角装饰框",
                        summary = "当前：${listOf("关闭", "双侧弧框", "四角短框").getOrElse(cfg.bracketStyle) { "关闭" }}（点按循环切换）",
                        onClick = { save(cfg.copy(bracketStyle = (cfg.bracketStyle + 1) % 3)) },
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
