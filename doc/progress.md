# 项目进展文档

## 日期：2026年4月7日

### 已完成任务
1. **项目检查与环境配置**：
   - 配置了合适的 Java 版本 (JDK 19) 和 Android SDK 路径。
   - 创建并配置了 `gradle.properties`，启用了 `android.useAndroidX=true` 和 `android.enableJetifier=true`，并设置了 `preferIPv4Stack=true` 以解决网络握手失败问题。
2. **依赖下载问题修复**：
   - 本地编译时，由于网络问题导致 Google 和 Maven Central 依赖下载超时或 TLS 握手失败，之前在 `settings.gradle` 中添加了阿里云镜像源（`maven.aliyun.com`）。
   - **GitHub Actions 修复**：GitHub Actions Runner 位于海外，使用阿里云镜像反而导致了依赖解析和下载错误（`Skipped due to earlier error` / `Could not download viewbinding-8.2.2.aar` 等）。因此，已将 `settings.gradle` 恢复为默认的 `google()` 和 `mavenCentral()` 以确保 CI 构建成功。
3. **资源配置修复**：
   - 修复了 `AAPT: error: <adaptive-icon> elements require a sdk version of at least 26` 错误，将适配图标移动到了 `mipmap-anydpi-v26` 目录下。
4. **代码编译错误修复**：
   - 修复了 `App.kt` 中 `BuildConfig` 无法解析的问题（在 `app/build.gradle` 中启用了 `buildConfig true`）。
   - 修复了 `TunForwarder.kt` 中由于超过 Byte 取值范围导致的数据类型转换错误（添加了 `.toByte()`）。
   - 添加了缺失的 `activity-ktx` 和 `fragment-ktx` 依赖，修复了 `activityViewModels` 引用未解析的问题。
5. **项目打包**：
   - 成功执行了本地 `./gradlew clean assembleDebug` 编译命令。
   - 项目编译成功，生成了调试版本的 APK 文件。
6. **一键打包脚本**：
   - 编写了 `build_apk.sh` 脚本，可一键执行项目的清理和 Release 版本打包。
7. **CI/CD 配置优化**：
   - 更新了 `.github/workflows/build.yml` 文件。
   - 将 GitHub Actions 中的 Java 版本由 17 改为了 19，以支持本地修复时的版本要求。
   - 在 Workflow 中添加了自动配置 `gradle.properties` 的步骤，以支持 `useAndroidX` 等配置。
   - 添加了在 GitHub Actions 中自动移动旧版自适应图标目录至 `mipmap-anydpi-v26` 的步骤。
   - 保留了原有的自动构建 Release APK 并上传至 Release 附件的机制。
8. **一键推送打 Tag 脚本**：
   - 编写了 `release_tag.sh` 脚本。
   - 实现了输入版本号一键同步推送本地代码分支，并创建与推送同名 Tag 至 Github 以自动触发上述的 Release 构建打包流程。
9. **Android 运行闪退问题修复 (Crash on Launch)**：
   - 修复了 `MainActivity` 界面启动时由于同时使用 `DarkActionBar` 主题又设置 `Toolbar` 引起的 `IllegalArgumentException: This Activity already has an action bar supplied by the window decor` 崩溃问题。将 `themes.xml` 的父主题改为了标准的 `Theme.MaterialComponents.DayNight.NoActionBar`。
   - 修复了因为直接调用 `getColor()` 导致在 Android 6 (API < 23) 以下设备中抛出 `NoSuchMethodError` 奔溃的问题，将其全部替换为了安全向下兼容的 `ContextCompat.getColor()`。

### 下一步计划
- 观察 GitHub Actions 中的重新编译是否通过。
- 确认没问题后，运行 `./release_tag.sh v1.0.1` 打正式版（Release）包供用户安装使用。
