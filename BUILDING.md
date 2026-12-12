# 从源码构建

项目使用 Java 和 Android SDK 命令行工具。构建脚本使用 Python 标准库，手机运行时无需安装 Python。主包不依赖 Gradle、远程下载脚本或外部模型文件。

## 开发环境

准备 Python 3.10 以上、**JDK 17**、Android SDK Platform 34 和 Android Build Tools 34.0.0。将 `JAVA_HOME` 指向 JDK 17 的根目录，将 `ANDROID_HOME` 指向 SDK 根目录。若使用 SDK Manager，需要的两个组件是 `platforms;android-34` 和 `build-tools;34.0.0`。已在 Windows 上使用 JDK 17 和 Python 3.12 验证。某些 JDK 21 编译的匿名内部类会使这版 D8 失败。

在仓库根目录执行

```sh
python scripts/build.py
```

先运行上下文预算和记忆检索测试，再编译资源、Java 与 DEX，完成 APK 对齐、签名和校验。调试签名首次写入用户目录下的 `.jingyu-android/debug.p12`，仅供本地测试。结果为 `dist/Jingyu-Android-1.0.0-debug.apk` 和对应的 SHA-256 文件。不要将调试包作为正式版本分发。

## 自行签名

正式包需要一个放在仓库外的 PKCS12 签名库，别名为 `jingyu`，私钥和签名库使用相同密码。可以用 JDK 的 keytool 创建，命令会提示输入密码。请替换示例文件名并确保父目录存在。

```sh
keytool -genkeypair -keystore ../my-release.p12 -storetype PKCS12 -alias jingyu -keyalg RSA -keysize 3072 -validity 10000
```

把 `JINGYU_KEYSTORE` 设为签名库的绝对路径，通过本地秘密管理工具或受保护的构建环境提供 `JINGYU_STORE_PASS`。避免把密钥或密码写进源码、命令历史和日志。

```sh
python scripts/build.py --release
```

正式产物是 `dist/Jingyu-Android-1.0.0.apk` 和同目录的 `.apk.sha256`。自行签名的包无法直接覆盖由其他密钥签名的同包名版本，请在独立设备或空白模拟器内测试。保管好自己的签名库，后续升级要延续签名并递增清单中的 versionCode。

## 代码导航

- `PhoneChatActivity` 管理本机身份、模型设置、聊天、图片输入和菜单。
- `PhoneHistory` 管理 SQLite 数据、引用、待回复状态和摘要续接。`ContextPolicy` 负责估算预算和选择记忆。
- `PhoneBrain` 发起模型请求并处理 Keystore 密钥。`PhoneArchive` 实现搜索、日记、记忆与备份导出。
- `WhaleCompanion` 为手帐提供本机接口。页面位于 `app/src/main/assets/cabin/`。改动网页接口时，保留离线加载和禁止任意跳转的限制。
- `CabinVisit` 处理用户开启后的定期任务。`WhaleDialog`、`BackdropGlass` 与聊天页面负责弹窗和背景样式。

## 提交前检查

1. 在空白安卓环境配置测试模型服务，验证列出模型和文字问答，再检查密钥留空复用与改地址后重新输入。
2. 用两个不同身份分别添加记忆，检查搜索、引用、摘要与模型请求是否只包含当前身份的内容。
3. 将上下文容量设为测试服务支持的较小值。制造长对话，检查摘要失败、请求超时及重试时，旧记录与待回复消息是否仍然存在。
4. 分别检查日记和记忆空白页、编辑器、列表、详情，测试深浅色、键盘弹出和横竖屏。
5. 使用模拟记录导出 JSON，核对内容及密钥排除情况。不要提交个人数据、签名、私有服务地址、构建产物和未获许可的资源。
