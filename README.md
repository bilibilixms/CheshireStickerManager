# 柴郡表情包

柴郡表情包是一款用 Java 开发的 Android 应用。它支持批量导入、自动去重、离线识别图片文字，以及将原图分享到微信或 QQ。

## 下载和安装

适用于 Android 9 及以上的手机。当前提供调试签名的测试版安装包。

1. 登录有仓库访问权限的 GitHub 账号，打开 [最新版本](https://github.com/bilibilixms/CheshireStickerManager/releases/latest)。
2. 在 **Assets** 中下载后缀为 `.apk` 的安装包。版本 `v0.1.0` 的安装包名为 `CheshireStickerManager-0.1.0.apk`。
3. 在手机上打开 APK，按系统提示安装。若系统要求授权，允许当前用于打开 APK 的浏览器或文件管理器安装应用。

## 使用方法

- **导入表情**。在主页点「导入」，从相册选图。也可以在相册或文件管理器里选图，点系统「分享」并选择「柴郡表情包」。应用按图片内容去重，每次最多导入 50 张，每张最大 40 MiB。
- **搜索和筛选**。在主页搜索框输入文件名或图片里已识别的文字。搜索框下方的标签可以横向滑动，点标签按分类筛选。点表情可预览原图、GIF 或动态 WebP。
- **管理分类**。点左上角头像，再点「分类」，即可新增或删除分类。「设置 → 分类管理」也能打开该页面。要把一张表情移到其他分类，打开表情详情，点「修改分类」。删除分类后，表情会变为未分类，仍可在「全部」中找到。
- **分享表情**。打开表情详情，点「分享到微信」「分享到 QQ」或「系统分享」，然后在接收应用内选择联系人。接收应用决定支持的文件格式和发送效果。

## 从源码构建

使用 JDK 17 和 Android SDK Platform 36。首次构建需要联网下载 Gradle 和依赖。可用 Android Studio 打开项目根目录并运行 `app`，也可在终端构建。

```bash
./gradlew :app:assembleDebug
```

Windows PowerShell 使用 `./gradlew.bat :app:assembleDebug`。生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。
