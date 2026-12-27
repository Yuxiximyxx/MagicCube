# 传统 Xposed 入口类只被 assets/xposed_init 以字符串引用，
# R8 看不到引用，必须整包保留，防止入口类被裁剪/改名。
-keep class io.github.yuxiximyxx.shadeclock.** { *; }
-keep class * implements de.robv.android.xposed.IXposedHookLoadPackage { *; }

# Xposed API 由 LSPosed 在运行时提供，APK 内不存在这些类
-dontwarn de.robv.android.xposed.**
-dontwarn android.content.res.XResources**

# 资源库增强（LibraryPlus 合入）：入口经 ToolboxHook 分发、Provider
# 在 Manifest 里以类名声明，整包保留防止裁剪/改名
-keep class io.github.yuxiximyxx.honortoolbox.libraryplus.** { *; }
# DexKit 使用 JNI
-keep class org.luckypray.dexkit.** { *; }
-dontwarn org.luckypray.dexkit.**

# MagicPods（v1.4.0 合入）：详情页被控制中心 hook 以类名字符串
# setClassName 直达、QS 磁贴在 Manifest 声明、配置类用
# kotlinx.serialization 生成序列化器，整包保留防改名/裁剪
-keep class io.github.yuxiximyxx.honortoolbox.magicpods.** { *; }

# PalmPurify（v1.6.0 合入）：hook 类在宿主进程被装载并反射
# 访问宿主与自身成员，整包保留防改名/裁剪
-keep class io.github.yuxiximyxx.honortoolbox.palmpurify.** { *; }

# BetterHeybox（v1.7.0 合入）：移植树（com.better.heybox）整包
# 保留——hook 类在宿主进程被装载、大量反射访问宿主与自身成员，
# 且有类名字符串自检（如 com.better.heybox 前缀判定）；Yuki 适配
# 层（com.highcapable.yukihookapi）是本仓自写 shim，一并保留。
# （v1.10.0：液态玻璃底栏整套移除，外部玻璃库
# com.example.liquidglass 的 keep 规则随之去掉。）
-keep class com.better.heybox.** { *; }
-keep class com.highcapable.yukihookapi.** { *; }

# MOS液态输入（v1.8.0 合入）：移植树（com.superboyyy.mosinputglass）
# 整包保留——hook 逻辑在宿主进程被装载、大量反射访问宿主与系统
# 玻璃类、且有包名前缀自检（ownerPrefix）；工具箱侧子包
# （wetypeglass）含 Manifest 声明的 Provider，一并保留
-keep class com.superboyyy.mosinputglass.** { *; }
-keep class io.github.yuxiximyxx.honortoolbox.wetypeglass.** { *; }

# LockPanel（v1.9.0 合入）：反编译移植树（lockpanel 子包）
# 整包保留——hook 类在 SystemUI 进程被装载、大量反射访问
# 宿主成员，Provider 在 Manifest 里以类名声明
-keep class io.github.yuxiximyxx.honortoolbox.lockpanel.** { *; }

# 锁屏岛（v1.17.0 合入 HonorLockIsland v0.6.0）：hook 类在
# SystemUI / 主题编辑进程被装载、大量反射访问宿主成员，
# 整包保留（与 lockpanel 同口径）
-keep class io.github.yuxiximyxx.honortoolbox.lockisland.** { *; }

# KeyFill（v1.11.0 合入）：移植树（com.mugua.keyfill）整包
# 保留——hook 类在系统框架与各输入法进程被装载、大量反射
# 访问宿主与框架成员；工具箱侧子包（inlinefill）含 Manifest
# 声明的渲染服务与 Provider，一并保留（渲染服务被框架以
# 组件名绑定，类名绝不能改）
-keep class com.mugua.keyfill.** { *; }
-keep class io.github.yuxiximyxx.honortoolbox.inlinefill.** { *; }

# 小星自动记账（XiaoxingAuto 合入，v1.11.28）：整包保留——确认窗
# Activity 被 hook 侧以类名字符串跨进程拉起、hook 类在微信/
# 支付宝进程反射宿主成员，Provider 在 Manifest 里以类名声明
-keep class io.github.yuxiximyxx.honortoolbox.xiaoxingauto.** { *; }

# 荣耀通透控件 SDK 11.0.0.134：AAR 内引用系统侧 R 类，R8 勿报缺失；SDK 类名保持
-dontwarn com.hihonor.**
-keep class com.hihonor.uikit.** { *; }
-keep class com.hihonor.dynamicanimation.** { *; }

# 光栅壁纸（v1.19.0 合入）：壁纸服务/hook 入口与配置类保名
-keep class io.github.yuxiximyxx.honortoolbox.aliveraster.** { *; }

# 光栅 Alive 二期离线抠图（v1.20.0）
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
