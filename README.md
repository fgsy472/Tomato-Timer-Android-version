# 🍅 Tomato Timer（番茄钟 · 安卓版）

零第三方依赖的原生 Android 番茄钟应用，Java 编写，不依赖 AndroidX，只用 Android SDK 自带 API。
与命令行版 [python-pomodoro-cli](https://github.com/fgsy472/python-pomodoro-cli) 功能对齐。

## 功能

- **专注 / 短休 / 长休自动流转**：默认 25 / 5 / 15 分钟，每完成 4 个专注自动进入长休，阶段结束自动进入下一阶段
- **开始 / 暂停 / 继续、跳过、重置**：跳过的专注不计完成数、也不触发长休
- **自定义时长**：专注、短休、长休分钟数可调，保存后持久化
- **任务名称**：可填写当前任务，如“写代码”
- **统计**：今日与总计的完成番茄数、专注分钟数、跳过次数，本地持久化保存
- **提醒**：阶段结束时震动 + 提示音 + 系统通知
- **进度显示**：剩余时间大字显示、进度条、本轮番茄圆点（🍅/⚪）
- 计时使用单调时钟，暂停期间不计时、无漂移；计时中保持屏幕常亮

## 下载 APK（编译好的应用）

编译好的 APK 不直接提交到 git 仓库（`.gitignore` 忽略了 `*.apk`），而是由
GitHub Actions 在每次 push 到 `main` 时自动编译，并发布到本仓库的
**[Releases](../../releases)** 页面。

1. 打开仓库的 **Releases** 页面
2. 下载最新版本的 `TomatoTimer.apk`
3. 传到安卓手机上点击安装（首次安装需在系统设置中允许浏览器/文件管理器“安装未知来源应用”）

> APK 使用 debug key 签名，可直接安装使用；如需上架应用商店，请换成自己的 release 签名。

系统要求：Android 8.0（API 26）及以上。

## 从源代码构建

### 方式一：Android Studio（推荐）

1. 用 Android Studio 打开本项目根目录
2. 等待 Gradle 同步完成（需要 JDK 17、Android SDK Platform 34、Build-Tools 34.0.0）
3. 连接手机或启动模拟器，点击 Run；或菜单 **Build → Build APK(s)**

### 方式二：命令行 Gradle

本仓库不包含 `gradle-wrapper.jar`（二进制文件），请使用本地安装的 Gradle 8.7+：

```bash
# 需要 JDK 17 和 Android SDK，并设置 ANDROID_HOME（或在 local.properties 写 sdk.dir）
gradle assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

版本组合：Android Gradle Plugin 8.5.2 + Gradle 8.7 + JDK 17，compileSdk / targetSdk 34，minSdk 26。

## 项目结构

```
.
├── .github/workflows/build.yml   # CI：编译 APK 并发布到 Releases
├── settings.gradle
├── build.gradle                  # AGP 8.5.2
├── gradle.properties
└── app/
    ├── build.gradle              # 包名 com.fgsy472.tomatotimer
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/fgsy472/tomatotimer/
        │   └── MainActivity.java # 全部计时逻辑与界面控制
        └── res/
            ├── layout/activity_main.xml
            ├── values/           # strings / colors / themes（中文界面）
            ├── drawable/         # 番茄图标（vector）、通知小图标
            └── mipmap-anydpi-v26/ic_launcher.xml  # 自适应图标
```

## 说明

- 统计与设置保存在应用的 SharedPreferences 中，卸载应用后清除
- 首次启动会请求通知权限（Android 13+），拒绝后仍有震动与提示音
- 应用无网络权限，不收集任何数据
