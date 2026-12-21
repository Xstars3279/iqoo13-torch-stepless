# iQOO 13 无级手电（TorchStepless）

为 **iQOO 13（PD2408 / V2408A，Android 15 / OriginOS）** 打造的手电筒无级调节工具，集成了独立 **Material You (M3 Expressive)** App、`torchd` 底层无级引擎，以及 **LSPosed 原生控制中心融合模块**。

> **纯用户态实现，不修改任何系统分区（`/system` / `/vendor` / `/product`），临时 Root 环境下也可随时停用或卸载恢复原样。**

## 核心特性

- **原生控制中心深度融合（LSPosed）**
  - 复用 OriginOS 控制中心原生手电筒图标与状态文字，短按磁贴直接接管开关。
  - 长按展开与「屏幕亮度」长按面板一致的圆润大药丸竖条（`setNightMode(0)` 防止深色反色、`PorterDuff.SRC_IN` 防顶角内缩、顶端/底端震动反馈 + 橡皮筋回弹动画）。
  - 底部一行 4 颗圆角方形快捷按钮：**月光档 / 解锁高亮 / 体感曲线 / PWM 频率**，圆角比例动态跟随系统 `mDetailRadius`。
  - 通过只绑定 **`127.0.0.1:47321`** 的回环 UDP 与 `torchd` 通信（带 ACK 与自动唤醒），跳过广播队列实现 `< 1 ms` 跟手延迟。
- **混合浅调制无级调光引擎（`torchd.c`）**
  - 保持 `led:switch_2 = 1` 常开，利用 PM8550 `symmetry-en` 实测得到的 **21 级静态半步表**（含 `[8,8,8,7]` 这类半步），在相邻档位间**仅对变化的单路通道**执行 `100 / 150 / 200 Hz` 浅调制 PWM（`SCHED_FIFO` 实时调度）。
  - 停在纯静态 DC 档位或关灯时工作线程彻底休眠（**0% CPU**）。
  - 关灯时自动执行 `restore_triggers()`，写回 `switch2_trigger` 与 `torch0..3_trigger`，保证系统相机与原生手电筒始终可用。
- **独立 App（零第三方依赖，仅 ~62 KB）**
  - 欢迎引导页（`SetupActivity`）：自动检测 Root 权限与 LSPosed 模块激活状态（Self-Hook），提供一键重启系统界面（`SystemUI`）按钮。
  - Material 3 Expressive 主界面：动态取色、三段拼接超厚胶囊滑块（可选左侧单灯「月光」纯 DC 段与右侧 `100%→147%` 超频段）、`γ=2.2` 体感曲线、PWM 频率分段选择器。
  - 灯珠实验室（`LabActivity`）：独立纯直流控制 `torch_0..3` 四路灯珠，切换亮灯掩码时自动 `switch_2` 重锁存。
  - 外部手电筒 / 相机占用时通过 `CameraManager.TorchCallback` 自动让出控制权。

## 实测硬件背景（PM8550）

| 项目 | 实测结果 |
|---|---|
| 驱动节点 | `c42d000.qcom,spmi:qcom,pm8550@1:qcom,flash_led@ee00` |
| 控制节点 | `/sys/class/leds/led:torch_0..3`（`max_brightness=500`）+ `led:switch_2` |
| 原厂四档 | `17 / 32 / 45 / 55` |
| 单路跳变 | `1, 16, 26, 36, 46`（约 `10 mA` 一档） |
| 四路同步跳变 | `1~7, 8~12, 13~17, 18~22, 23~27, 28~30...`（1~55 约 11 档，含半步约 21 档） |
| 单灯月光 | 锁存 `[15, 0, 0, 0]` 约 `90 lux`，比四灯最低 `[7, 7, 7, 7]`（约 `151 lux`）再暗约一半 |
| `switch_2` 切换 | 重新使能有延时，100 Hz 开关 PWM 无法点亮；须保持 `switch_2=1` 常开并仅改 `torch_*` |

## 安装与使用

1. 从 Releases 下载或自行编译 `TorchStepless.apk` 并安装。
2. 打开 **无级手电**，授予 **Root 权限**。
3. 在 **LSPosed 管理器** 中启用 **「无级手电」** 模块，作用域勾选 **「系统界面」（`com.android.systemui`）** 和 **「无级手电」（`com.iqoo.torchstepless`）**。
4. 回到 App 欢迎页，点击 **「重启系统界面 (SystemUI)」** 即可生效。
5. **恢复原样**：在 LSPosed 中关闭本模块或直接卸载 App，重启一次 `SystemUI` 即 100% 恢复原生手电筒行为。

## 本地编译（Windows）

需要安装 Android SDK（`platforms/android-36`、`build-tools/36.0.0`）、NDK（`28.2+`）以及 JDK 17/21（默认复用 Android Studio 自带 JBR）。无 Gradle 依赖，秒级编译：

```powershell
.\build.ps1
```

可选参数：`-Install`（编译后通过 adb + root 安装并重启 SystemUI）。

## 安全说明与免责声明

- 默认安全上限对齐原厂（`53` / `100%`）；开启 **「解锁高亮 147%」** 后超过原厂功率，请注意控制点亮时长与机身发热。
- 本项目仅在 iQOO 13（`PD2408 / V2408A`）Android 15 上实测，其它机型硬件节点与 `SystemUIPlugin` 类名可能不同，请勿直接盲刷。
- 使用本项目造成的任何设备异常或风险由使用者自行承担。

## 许可协议

本项目采用 [MIT License](LICENSE) 开源。
