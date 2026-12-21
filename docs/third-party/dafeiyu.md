# 大肥鱼桌宠素材

[PC2005-cloud/dsh-pet](https://github.com/PC2005-cloud/dsh-pet) 的[素材与署名说明](https://github.com/PC2005-cloud/dsh-pet/blob/41adc398ee51c7cd966e01f8d97a906c7a363199/README.md#许可)将角色形象与代码分开授权。本项目使用了 26 段透明动画，未引入上游插件代码。

- 原型「溟月」由 [上善无形](https://space.bilibili.com/4456176) 创作。鲸鱼娘由 [ZipZipPipe](https://space.bilibili.com/4168597) 设计，属于社区二创。
- 动画由 [PC2005-cloud](https://github.com/PC2005-cloud/dsh-pet) 提供。[原作者声明](https://www.bilibili.com/opus/1247156596114456581)与[形象许可](https://creativecommons.org/licenses/by-nc-sa/4.0/deed.zh-hans)要求署名、非商业性使用、相同方式共享。
- `ui/assets/pets/dafeiyu/` 中的 WebP 和 `uikit/src/main/res/drawable-nodpi/pet_default.webp` 按 CC BY-NC-SA 4.0 提供。应用的商业许可不含这些素材的商业使用权。商业发行前请替换全部素材或另获授权。公开发布衍生作品时请保留上游仓库链接和[随包署名](../../ui/assets/pets/dafeiyu/NOTICE.txt)。

## 复现

使用上游提交 `41adc398ee51c7cd966e01f8d97a906c7a363199` 的 [WebM 文件](https://github.com/PC2005-cloud/dsh-pet/tree/41adc398ee51c7cd966e01f8d97a906c7a363199/dsh-pet/assets/webm)。安装带 libvpx-vp9、libwebp 和 libwebp_anim 的 FFmpeg 及 webpmux 后，在本仓库根目录运行以下命令。可通过环境变量 `FFMPEG` 指定可执行文件。

```sh
bash scripts/prepare-builtin-pet.sh /path/to/dsh-pet/dsh-pet/assets/webm
```

脚本逐段记录映射和采样参数。裁去两侧留白，保留透明通道和统一脚底位置，截取动作片段并调整速度，输出 192×180 动画及一张静态图。Flutter 预览和 Android 悬浮窗共用同一套动画。
