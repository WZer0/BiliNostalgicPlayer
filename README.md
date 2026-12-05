# Bili Nostalgic Player (Cache All Clear)

一款专为 Android 打造的**只读**哔哩哔哩离线缓存播放器，用于本地怀旧回看与技术学习。支持在新版客户端已无法正常播放的早期（2016–2017 年前后）多段 `.blv` / `.flv` / `.mp4` 缓存以及现代音视频分离的 DASH / AV1（`video.m4s` + `audio.m4s`）缓存，并忠实保留本地 XML 弹幕与高级弹幕体验。

> **严格只读原则**：本应用仅对缓存目录执行只读读取，**绝不修改、移动、重命名或删除**源目录中的任何文件。

---

## 核心特性

- **全时期离线缓存兼容（基于 `libmpv`）**
  - 支持早期单段/多段 `.blv`、`.flv`、`.mp4`（含实际内容为 FLV 的旧缓存格式）无缝拼接播放。
  - 支持现代 DASH 音视频分离流（`video.m4s` + `audio.m4s`，通过 `edl://` 合并播放，含 H.264 / HEVC / AV1 等硬件解码）。
  - 自动识别 DRM 加密条目并给出明确提示，不进行任何解密或绕过处理。
- **弹幕渲染（标准 XML + Mode 7 高级弹幕）**
  - 原生 Canvas 高帧率弹幕渲染，支持滚动/顶部/底部弹幕及 **Mode 7** 定位/渐变/移动/旋转/路径高级弹幕。
  - 极简弹幕控制面板：弹幕开关、字号缩放、透明度调节、显示区域限制（`1/4 屏` / `半屏` / `3/4 屏` / `全屏`）。
- **Shizuku 双引擎只读访问 & 快速启动**
  - 在不依赖系统全盘存储特权的前提下，通过 Shizuku 只读读取 `/storage/emulated/0/Android/data/tv.danmaku.bili/download`。
  - 同时集成 `UserService`（AIDL）与 `ShellMediaBridge`（`app_process` 本地 HTTP 只读桥）双引擎，解决部分系统（如 Xiaomi HyperOS / 联发科平台）`UserService` 绑定卡死问题。
  - 本地索引持久化缓存，冷启动后快速呈现已缓存列表。
- **手势与信息面板**
  - 播放器支持长按 `2x` / `3x` 倍速（低延迟 `aaudio` + `autosync` 平滑同步，无弹幕闪回）、左滑亮度、右滑音量、横向滑动进度与边缘防误触保护区。
  - 列表页长按视频卡片可弹出详情底部面板，展示本地缓存元数据（大小、编码/分段、`av/BV` 号等）以及通过 WBI 签名接口获取的线上信息。
- **怀旧视觉风格**
  - 启动页采用经典 **2233 干杯** 插画搭配 `Danmaku All Clear` 标识，桌面图标采用优化重绘的矢量**抖动的小电视**自适应图标。

---

## 运行前提与使用说明

1. 设备要求：`Android 8.0+ (minSdk 26)`，`arm64-v8a` 架构。
2. 激活 [Shizuku](https://shizuku.rikka.app/)（无线调试或 Root 均可），并授权本应用访问 Shizuku。
3. 首次打开后点击授权/刷新，应用将只读扫描默认 B 站离线缓存目录（`/storage/emulated/0/Android/data/tv.danmaku.bili/download`），也可在右上角设置中修改目录路径。

---

## 本地构建与测试

### 环境要求
- JDK 17+（例如 Android Studio 自带 JBR，可通过 `JAVA_HOME` 指定）
- Android SDK（`compileSdk = 37`，`build-tools = 36.0.0`）
- Gradle Wrapper `9.6.0`（项目自带 `gradlew` / `gradlew.bat`）

### 编译 Debug / 运行单元测试

在项目根目录执行：

```powershell
# 如需针对真实离线缓存样本目录运行集成测试，可设置环境变量：
$env:BILI_CACHE_SAMPLE_DIR = "你的本地样本目录路径"

.\gradlew.bat testDebugUnitTest assembleDebug
```

输出位于 `app/build/outputs/apk/debug/app-debug.apk`。

### 签名构建 Release APK（可选）

如需构建带正式签名的 Release APK，可在项目根目录新建 `keystore.properties`（已被 `.gitignore` 忽略，切勿提交到仓库）：

```properties
storeFile=keystore/release.jks
storePassword=你的keystore密码
keyAlias=你的alias
keyPassword=你的key密码
```

随后执行：

```powershell
.\gradlew.bat assembleRelease
```

输出位于 `app/build/outputs/apk/release/app-release.apk`。

---

## 怀旧致敬与非商业学习声明（版权与免责声明）

1. **项目性质**：本项目为个人怀旧向技术学习与研究作品，旨在帮助用户通过只读方式回看**个人设备中早已合法缓存的本地离线视频与弹幕文件**，仅用于个人学习、技术交流与非商业用途，**严禁将本项目或其编译产物用于任何商业用途**。
2. **版权归属**：
   - 应用内启动页使用的“2233 娘干杯”美术插画、桌面图标致敬的“抖动的小电视”形象以及“bilibili”相关商标/美术元素之著作权与商标权均归 **上海宽娱数码科技有限公司 / bilibili** 及原作者所有；本项目与哔哩哔哩官方无任何关联或从属关系。
   - 本项目仓库与代码基于 MIT 协议开源，但上述官方角色形象与美术资源**不包含在开源授权范围内**。如版权方认为相关展示不妥或要求下架/替换，请通过 Issue 联系，将在收到通知后第一时间予以移除或替换。
3. **合规声明**：本应用不包含任何加密视频解密、DRM 绕过或付费内容破解逻辑；对于受 DRM 保护的本地缓存仅做状态识别并提示无法播放。在线信息查询仅访问公开 Web 接口用于展示视频基础档案。

---

## 开源致谢

- [mpv](https://github.com/mpv-player/mpv) & [dev.jdtech.mpv:libmpv](https://github.com/jarnedemeulemeester/libmpv-android)
- [Shizuku](https://github.com/RikkaApps/Shizuku)
- [Coil](https://github.com/coil-kt/coil)
- [Jetpack Compose](https://developer.android.com/compose)
