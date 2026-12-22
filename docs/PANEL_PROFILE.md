# Panel Profile 与 ADB 配置接口参考

HomeView 默认通过 Home Assistant 实体自动发现开箱即用。对于存在硬件差异（如特殊背光区间、机身实体按键、原厂门禁包名）或家中存在多个同类传感器需要显式指定的场景，可以通过 `panel_profile` JSON 进行精细微调，**无需重新编译 APK**。

---

## 1. ADB `CONFIG` 广播接口

```bash
adb shell am broadcast \
  -a io.github.stuttererchen.homeview.CONFIG \
  -n io.github.stuttererchen.homeview/.ConfigReceiver \
  <参数...>
```

### 支持的参数

| 参数 | 类型 | 说明 |
|---|---|---|
| `--es ha_url <url>` | String | Home Assistant 地址，支持 `http://` 与 `https://`（如 `http://192.168.1.10:8123`） |
| `--es ha_token <token>` | String | Home Assistant 长期访问令牌（Long-Lived Access Token） |
| `--es dashboard_path <path>` | String | Lovelace 仪表盘路径（留空 `""` 使用默认仪表盘或自动发现） |
| `--es orientation <mode>` | String | 屏幕方向：`landscape`（横屏，默认）、`portrait`（竖屏）、`auto`（自动旋转） |
| `--es intercom_package <pkg>` | String | 置顶的原厂门禁 / 原厂桌面包名 |
| `--ei standby_idle_sec <sec>` | Int | 无操作进入应用内 StandBy 的秒数（默认 `90`，`0` 为关闭） |
| `--es panel_profile '<json>'` | String | 整段写入自定义 Profile JSON；传 `default` 恢复默认 |
| `--ez dump_status true` | Bool | 打印当前运行状态 JSON（不含 Token） |
| `--ez list_launchers true` | Bool | 列出本机所有注册了 `CATEGORY_HOME` 的桌面/门禁包名 |

---

## 2. `panel_profile` JSON 字段说明

所有字段均为**可选**，未填写的项自动回退到设备默认值或 HA 自动发现。

```json
{
  "minBrightness": 10,
  "maxBrightness": 255,
  "defaultAwakeBrightness": 135,
  "absentAwakeBrightness": 48,
  "standbyMaxBrightness": 210,

  "indoorTempEntity": "sensor.living_room_temperature",
  "indoorHumidityEntity": "sensor.living_room_humidity",
  "outdoorTempEntity": "sensor.outdoor_temperature",
  "weatherEntity": "weather.home",
  "presenceEntity": "binary_sensor.living_room_presence",
  "luxEntity": "sensor.living_room_illuminance",
  "pm25Entity": "sensor.air_purifier_pm25",
  "lockEntity": "lock.front_door",
  "lockBatteryEntity": "sensor.front_door_battery",
  "curtainEntity": "cover.living_room_curtain",
  "primaryClimateEntity": "climate.living_room_ac",
  "primaryMediaEntity": "media_player.living_room_tv",

  "tempSensors": [
    "sensor.living_room_temperature",
    "sensor.bedroom_temperature"
  ],
  "lightSwitches": [
    "switch.living_room_ceiling_light",
    "switch.living_room_led_strip"
  ],
  "scenes": [
    { "entity": "scene.movie_mode", "name": "观影模式", "icon": "mdi:movie-open-star-outline", "accent": "media" },
    { "entity": "scene.dining_mode", "name": "用餐模式", "icon": "mdi:silverware-fork-knife", "accent": "warm" },
    { "entity": "scene.good_night", "name": "晚安", "icon": "mdi:weather-night", "accent": "sky" },
    { "entity": "scene.away_mode", "name": "出门", "icon": "mdi:door-open", "accent": "away" }
  ],
  "physicalKeys": {
    "judian.intent.action.key1": { "entity": "scene.dining_mode", "label": "用餐模式" },
    "judian.intent.action.key2": { "entity": "light.living_room_main", "label": "客厅主灯" },
    "judian.intent.action.key3": { "entity": "light.hallway", "label": "过道灯" }
  },
  "iconOverrides": {
    "switch.living_room_ceiling_light": "hp-ceiling-rect",
    "switch.living_room_led_strip": "hp-led-strip",
    "climate.living_room_ac": "hp-ac-tower"
  }
}
```

### 字段详解

- **背光参数**：
  - `minBrightness` / `maxBrightness`：硬件 `SCREEN_BRIGHTNESS` 有效范围（通用安卓为 `10..255`，聚点 M10 内置默认为 `7..205`）。
  - `defaultAwakeBrightness`：默认亮屏亮度。
  - `absentAwakeBrightness`：有人/无人雷达触发「无人时降亮」的目标亮度。
  - `standbyMaxBrightness`：StandBy 屏保状态下的最高亮度上限。
- **`lightSwitches`**：如果你的部分吸顶灯/灯带在 HA 里以 `switch.*` 接入而非 `light.*`，加入此数组即可纳入顶部「照明」计数、房间指示点与一键全关。
- **`scenes`**：自定义首页顶部 4 个场景胶囊；`accent` 支持 `media` / `warm` / `dining` / `away` / `sky`。
- **`physicalKeys`**：将中控屏硬件按键广播 Action 映射到 HA 实体或指定服务（可选加 `"domain"` 与 `"service"` 字段覆盖默认的 toggle/turn_on 行为）。
- **`iconOverrides`**：为特定实体指定内置精致彩绘图标（如 `hp-ceiling-rect`、`hp-ceiling-round`、`hp-panel-light`、`hp-downlight`、`hp-spotlight`、`hp-led-strip`、`hp-pendant-triple`、`hp-bedside-lamp`、`hp-ac-tower`、`hp-ac-wall`、`hp-speaker-homepod`、`hp-speaker-stanmore` 等）。

### 写入示例（macOS / Linux 终端）

```bash
adb shell "am broadcast -a io.github.stuttererchen.homeview.CONFIG -n io.github.stuttererchen.homeview/.ConfigReceiver --es panel_profile '{\"minBrightness\":7,\"maxBrightness\":205,\"lightSwitches\":[\"switch.living_ceiling\"]}'"
```
