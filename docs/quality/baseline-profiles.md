# Baseline Profile 维护

[质量目录](README.md) · [性能测量](performance.md)

已提交数据在 [app/src/release/generated/baselineProfiles](../../app/src/release/generated/baselineProfiles)，普通 Release 使用它们，但不会自动重新采集。目录只放 Profile 数据，说明文件放在本页。

## 采集

在符合工具要求的专用设备上运行：

```powershell
./build.ps1 -Tasks @(':app:generateReleaseBaselineProfile', '-PlocalReleaseSigning=true')
```

`ReadingBaselineProfile.startup` 收集启动路径并加入 startup profile；`localNavigation` 收集本地导航，不加入 startup profile。配置分别见 [app](../../app/build.gradle.kts)、[benchmark](../../benchmark/build.gradle.kts) 和[采集代码](../../benchmark/src/main/java/cc/novelia/benchmark/ReadingBenchmark.kt)。

审查生成文件，确保启动规则没有混入非启动操作，再提交。采集成功后仍需同设备、同条件比较启动与帧指标。

## 源码移动后的处理

Kotlin 包、文件生成类、Compose/R8 合成名称变化会使旧描述符失效。仅更新 imports 不会更新 Profile；不要手工猜测新的 lambda 名称。

2026-10-11 目录整理时迁移了 `DownloadFiles` 的类和方法描述符，并核对了包含 `cleanup$default` 在内的编译后方法签名。当时没有重新采集。

2026-12-24 清理代码后，用重新编译的 Debug 和 Release 产物复核了两份 Profile。每份仍有 53 条规则引用了两个变体的 Kotlin 编译目录中都找不到的 16 个 `NoveliaApplication` 合成类。本次保留原始采集结果。下次请在专用设备上按上文流程重新采集，核对启动和本地导航的覆盖范围，测量性能并更新本段记录。
