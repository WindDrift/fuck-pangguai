# 构建指南

本文说明如何从源码构建 Debug、Release 与诊断（diagnostic）包，以及如何配置本地 API 凭据。

## 环境要求

| 项目 | 版本 |
| --- | --- |
| JDK | 21 |
| Android SDK | Platform 37.2、Build-Tools 37.0.0 |
| Gradle | 使用仓库自带 Wrapper |
| minSdk | 31（Android 12） |
| compileSdk / targetSdk | 37.2 / 37 |
| Kotlin / AGP | [版本目录](../gradle/libs.versions.toml) / 9.5.1 |

设置 `JAVA_HOME` 指向 JDK 21，并确保 Android SDK 路径可用。可以在根目录 `local.properties` 写入：

```properties
sdk.dir=/path/to/Android/Sdk
```

也可以通过 `ANDROID_HOME` 环境变量提供 SDK 路径。`local.properties` 已被 `.gitignore` 排除，不要提交。

## 获取源码

```bash
git clone https://github.com/WindDrift/fuck-pangguai.git
cd fuck-pangguai
```

## 配置 API 凭据

应用调用官方接口时需要构建者提供凭据。仓库不包含、也不提供获取方式。

1. 复制模板：

   ```bash
   cp secrets.properties.example secrets.properties
   ```

2. 填入有权使用的值：

   ```properties
   appSecret=your-app-secret
   locationSecret=your-location-secret
   ```

3. `locationSecret` 留空时会回退到 `appSecret`。`secrets.properties` 已被忽略，切勿提交。

CI 或其他无文件环境使用环境变量：

```bash
export QIEKJ_APP_SECRET=your-app-secret
export QIEKJ_LOCATION_SECRET=your-location-secret
```

构建脚本会把这些值注入 `BuildConfig`。**未配置时仍可编译和运行，但登录、扫码和接水等联网功能会失败**，这不是应用 Bug。

发布签名使用另一组配置（`keystore.properties`），与 API 凭据互不影响，详见[发布指南](release.md)。

## 构建命令

Linux / macOS：

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:assembleDiagnostic
```

Windows 使用 `gradlew.bat` 加相同任务。

产物：

- Debug：`app/build/outputs/apk/debug/app-debug.apk`
- Release：`app/build/outputs/apk/release/app-release.apk`
- 诊断：`app/build/outputs/apk/diagnostic/app-diagnostic.apk`
- 未配置签名时：`app/build/outputs/apk/release/app-release-unsigned.apk`（diagnostic 同理）

Release 与 diagnostic 默认开启 R8 与资源压缩。缺少签名配置不会阻止构建，只会产出未签名包；CI 发布会严格要求正式签名。主分支自动构建及手动触发的构建工作流只生成构建产物，不创建 Release；发布仅由 tag 工作流执行。

### 诊断构建

`diagnostic` 由 `release` 派生，使用同一包名、versionCode 与正式签名，可以与正式版互相覆盖安装。区别是：

- `versionName` 追加 `-diagnostic`，应用名显示“去他妈的胖乖生活（诊断）”。
- 记录 Debug 级事件与 16 KB 响应预览；Release 只记录 Info+ 与 4 KB 预览。
- 不开放 token 导入，演练模式默认关闭。
- 构建脚本显式设置 `isShrinkResources = true`，因为 `initWith(release)` 不会复制该属性。

接水或支付进行中不要安装诊断包：覆盖安装会结束应用进程。本地缺少 keystore 时 diagnostic 仍可编译，但产物未签名，不能用于覆盖安装正式版。

## 测试与静态检查

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

Pull Request 与主分支 push 会运行单元测试、lint、Debug 构建及无签名凭据的 diagnostic 编译；在 GitHub 分支保护规则中将 `Build verification / verify` 设为必需检查后，这些检查作为合并门禁。tag 发布只接受同一提交的 `Build verification / verify` 检查成功后继续。

全部单元测试均为 JVM 测试，不依赖真机。涉及相机、NFC、定位、前台服务和支付的路径需要真机验证，见[测试与验收](testing.md)。

常用组合：

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDiagnostic
```

诊断相关 JVM 测试覆盖存储/清理、筛选、统计、导出 ZIP、崩溃记录、接水 trace 归约与扫码/确认 trace 关联；相机、NFC、定位、前台服务与真实支付仍需真机验证。

## 依赖说明

- UI 使用 [版本目录](../gradle/libs.versions.toml) 中的 Miuix 版本，依赖 Compose 1.13（BOM 2026.11.01），要求 compileSdk 37.2。
- 依赖从 Maven Central 与 Google Maven 解析，不需要 GitHub Packages 凭据。
- 网络层使用 OkHttp、Retrofit 与 kotlinx.serialization；相机使用 CameraX，二维码解码使用 ZXing。
- 通用小票充值使用支付宝官方 SDK `com.alipay.sdk:alipaysdk-android:15.8.35`，从 Maven Central 解析。该 SDK 为闭源 AAR，会增加 APK 体积；其许可与再分发条件以支付宝官方声明为准。
- Release 构建会保留 `com.alipay.**` 并忽略其可选依赖告警，以确保混淆后仍能拉起支付宝；发布前应安装 release 包并打开充值页做冒烟检查，但不要在自动化流程中发起真实扣款。
- 内置 LSPosed 模块使用 `io.github.libxposed:api` 与 `io.github.libxposed:service` 102.0.0：API 为 `compileOnly`（运行时由框架提供），Service 随 APK 打包用于写 Remote Preferences。`app/src/main/resources/META-INF/xposed/` 下的三个文件会进入所有构建，R8 规则保留入口类并按混淆结果改写 `java_init.list`。修改 Hook 后需在真机上重启 NFC 进程或手机验证。
- 版本集中在 `gradle/libs.versions.toml`，升级依赖时优先修改这里。

## 常见构建问题

### 找不到 Android SDK

确认 `local.properties` 的 `sdk.dir` 或 `ANDROID_HOME` 指向已安装 Platform 37.2 的 SDK。路径使用本机实际位置，不要照搬他人的示例。

### JDK 版本不匹配

Gradle 与 Android 插件需要 JDK 21。执行 `java -version` 确认版本；IDE 中还需检查 Gradle JDK 设置。

### 构建成功但登录失败

检查 `secrets.properties` 或 `QIEKJ_*` 环境变量是否已配置，并重新执行一次构建。修改凭据后建议先清理再构建：

```bash
./gradlew clean :app:assembleDebug
```

### 构建配置缓存了旧值

如果启用了 Gradle 配置缓存，修改 `secrets.properties` 后可使用：

```bash
./gradlew --no-configuration-cache clean :app:assembleDebug
```

### 资源或符号错误

先尝试 `./gradlew clean`，确认没有混用不同 JDK 或未同步的生成文件。仍无法解决时附完整报错和 `./gradlew --version` 输出提交 Issue。

## 相关文档

- [发布指南](release.md)
- [调试指南](debug.md)
- [测试与验收](testing.md)
