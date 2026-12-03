# 拼豆图纸（BeadPattern）

选一张照片，生成拼豆图纸：缩放到指定格数 → 匹配到色板颜色 → 输出带坐标、网格线、分板线和颜色用量清单的 PNG。支持通过 GitHub Releases 在 App 内自动更新。

## 功能

- 从相册选图，宽度 8–150 格可调，高度按原图比例自动计算
- 限制最多使用的颜色数（把用量最少的颜色并入最接近的颜色）
- 对比度、饱和度调节；可把白色/透明背景当作空白
- 预览可双指缩放、拖动，双击复位
- 颜色清单显示每种颜色的用量，点一行可在图纸上高亮该颜色
- 红色分板线（每 10 / 29 / 52 格）方便分块拼
- 导出 PNG（含坐标和颜色清单）
- 导入自己的色卡 CSV，让色号和实物豆子对应
- 应用内自动更新（见下）

## 关于色板

内置的是一套**通用近似色板**（48 色），色值是按常见拼豆色系估的，**不对应任何品牌的官方色号**。如果你要和 Perler / Hama / Artkal / MARD 等的实物豆子一一对应，请在 App 右上角“更多 → 导入色板（CSV）”导入你自己的色卡。格式见 `palette-example.csv`：

```
色号,名称,#RRGGBB
```

名称可省略，分隔符可用逗号、分号或制表符，无法解析的行（如表头）会被跳过。官方色卡的 RGB 值请以品牌提供的资料或你对实物校色后的结果为准。

## 本地构建

需要 JDK 17 和 Android SDK（compileSdk 35）。仓库里没有带 Gradle Wrapper，两种方式任选：

- 用 Android Studio 直接打开本目录，按提示同步即可；
- 或命令行：`gradle wrapper --gradle-version 8.9` 生成 wrapper 后执行 `./gradlew assembleDebug`。

本地构建时更新仓库是占位值 `OWNER/REPO`，App 里“检查更新”会提示未配置。需要在本地测试更新时加参数：`-PgithubRepo=你的用户名/仓库名`。

## 自动更新是怎么工作的

1. App 启动时请求 `https://api.github.com/repos/<owner>/<repo>/releases/latest`，把最新 Release 的标签（如 `v1.2.0`）和当前 `versionName` 比较；
2. 有新版本则弹窗显示 Release 说明，点“下载并安装”后下载 Release 里的 `.apk` 附件，校验文件大小和 SHA-256（GitHub 提供 digest 时）；
3. 通过系统安装器安装。首次需要在系统设置里允许本 App“安装未知应用”。

**限制，务必留意：**

- 仓库必须是**公开**的。私有仓库的 Release 附件需要登录凭证，App 里没有也不应该内置令牌。
- **签名必须始终一致**，否则系统拒绝覆盖安装。所以一定要用同一个 keystore 签每个版本，并妥善备份它；丢了就只能让用户卸载重装。
- `versionCode` 必须递增。CI 里用的是 `github.run_number`，只要版本都是通过 CI 发布的就能保证递增。
- 本地 debug 签名的包和 CI 发布的包签名不同，无法互相覆盖，测试更新前请先卸载本地版本。

## 用 GitHub Actions 发布（推荐，不用本地装 Android 环境）

### 1. 生成签名文件（只做一次）

```bash
keytool -genkeypair -v -keystore release.jks -alias beadpattern \
  -keyalg RSA -keysize 2048 -validity 10000
```

按提示设置密码。**把 `release.jks` 和密码备份好，不要提交到仓库**（`.gitignore` 已忽略 `*.jks`）。

### 2. 把签名信息放进仓库 Secrets

仓库 → Settings → Secrets and variables → Actions → New repository secret，添加四个：

| 名称 | 内容 |
| --- | --- |
| `KEYSTORE_BASE64` | `base64 -w0 release.jks` 的输出（macOS 用 `base64 -i release.jks`） |
| `KEYSTORE_PASSWORD` | keystore 密码 |
| `KEY_ALIAS` | 上面的 `beadpattern` |
| `KEY_PASSWORD` | key 密码 |

### 3. 打标签发布

```bash
git tag v1.0.0
git push origin v1.0.0
```

工作流会编译、签名并创建 Release，附件名形如 `BeadPattern-1.0.0.apk`。第一次安装请从 Release 页面下载 APK 手动安装；之后再发 `v1.0.1` 等新标签，已安装的 App 就会提示更新。

也可以在 Actions 页面手动运行工作流，APK 会作为 artifact 上传，但不会创建 Release。

## 目录结构

```
app/src/main/java/app/beadpattern/
  Palette.kt           色彩转换、内置色板、自定义色板读写
  PatternGenerator.kt  区域平均缩放 → Lab 最近色匹配 → 限制颜色数
  PatternRenderer.kt   画图纸（格子、编号、网格线、分板线、颜色清单）
  Updater.kt           GitHub Releases 检查、下载、校验、调起安装
  BeadViewModel.kt     状态与异步任务
  Ui.kt / MainActivity.kt  Jetpack Compose 界面
.github/workflows/release.yml   标签触发的编译、签名、发布
```

## 已知局限

- 颜色匹配用的是 Lab 空间的欧氏距离，没有做抖动（dithering），渐变区域会有色带。
- 人像和复杂背景转出来效果一般；主体清晰、背景简单的图片（宠物、卡通、Logo）更好。
- 本项目代码在没有 Android 环境的沙箱里写成，尚未在真机上跑过；首次构建或运行如果有报错，把报错贴出来即可修。
