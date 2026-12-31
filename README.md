# 塔科夫本地地图服务 (TarkovMapServer)

低资源占用的《逃离塔科夫》本地网页地图服务：Java 21 + Spring Boot 3，
浏览器打开即用，支持**截图文件名自动定位**（解析游戏官方截图文件名中的坐标，不读图片、不读内存、不注入）。

## 快速开始

```bat
build.bat     :: 编译（首次会下载依赖）
run.bat       :: 启动服务
```

浏览器访问 <http://localhost:8080>

## 使用说明

| 功能 | 操作 |
| --- | --- |
| 切换地图/楼层 | 顶部下拉框、楼层按钮（默认停在 1 层） |
| 图层筛选 | 左侧勾选（撤离点/出生点/任务…），按图层名跨地图记忆 |
| 自动定位 | **默认开启**：自动读取截图目录取新截图并标记位置，游戏内按 `PrtSc` 即刷新（按钮可暂停/恢复） |
| 跨图识别 | 勾选后不锁定当前地图，由服务端自动判断所在地图 |
| 缩放/平移 | 滚轮缩放、拖拽平移、右下角按钮 |
| 多人联机 | 进入网页输入 ID；定位成功后自动上报位置，队友进入地图即可互相看到（绿色箭头 + 对方 ID） |
| 设置 | 右上角「⚙ 设置」：截图目录自定义 / 自动识别 / 快捷键录制 |

截图目录默认 `文档\Escape from Tarkov\Screenshots`，推荐在「⚙ 设置」里改（支持**自动识别**候选目录，
保存到 `data/config.json` 并立即重启监听，无需重启服务）；也可以用环境变量覆盖：

```bat
set TARKOV_SCREENSHOTS_DIR=D:\Tarkov\Screenshots
set TARKOV_MAP_PORT=8080
```

> - 必须使用**游戏内截图键**（默认 PrtSc）产生的截图，文件名才带坐标；Steam 截图无法定位。
> - 自动读取到的截图默认**不删除**，`application.yml` 中 `tarkov.watch.auto-delete: true` 可改为自动删除。
> - 各地图的世界坐标矩形存在天然重叠（海关/灯塔/森林等互相覆盖），所以**默认在当前选中的地图内定位**（与 wiki 行为一致），
>   只有点超出当前地图范围时才自动切换；「跨图识别」勾选后每次都自动判图（结果附带候选地图列表）。

## 游戏内悬浮窗（不切出游戏看地图）

基于 Electron 的**透明置顶悬浮窗**：游戏内按全局热键（默认 `Ctrl+Alt+M`，可在设置中录制更改）
即可在游戏画面上呼出/隐藏地图，自动跟随截图定位（换图、换楼层、居中到玩家），头部可拖拽、滚轮缩放，
`Esc` 隐藏、`✕` 退出。

```bat
run.bat             :: 1. 先启动地图服务
overlay\start.bat   :: 2. 启动悬浮窗（首次会安装 Electron 依赖，约 100MB）
```

> - **游戏必须设为「无边框全屏」或「窗口化」**，独占全屏下悬浮窗无法叠加显示。
> - 悬浮窗是纯视觉窗口，不注入、不读内存，只轮询服务端定位接口。
> - Node.js 未安装也能用：首次运行 `overlay\start.bat` 会引导安装；
>   本仓库已自带便携版 Node（`.toolchain\node`），start.bat 会优先使用。
> - 悬浮窗进程常驻约 250~400MB 内存（Chromium），不用时 `✕` 退出即可。

### 局域网多人使用（通过 `http://<服务端IP>:8080`）

- **网页主功能**开箱即用：服务监听 `0.0.0.0:8080`，同网段浏览器直接访问即可
- **悬浮窗必须装在各自的游戏电脑上**（它是桌面程序，浏览器无法替用户弹出）：
  把 `overlay/` 目录复制过去（或整个项目），首次运行 `start.bat` 安装依赖，
  然后用服务器地址启动一次：`start.bat http://10.0.0.6:8080`（改成实际服务端 IP，
  会写入 `overlay/config.json`，之后直接双击 `start.bat` 即可）
- **定位数据来源**：
  - 自动定位默认开启，监听的是**服务端机器**的截图目录取最新截图；远程玩家的截图在自己电脑上，
    需要把截图目录设为共享（在设置里填 UNC 路径如 `\\服务端主机\Screenshots`），或者各自本地跑一套服务
  - 服务端保留 `POST /api/locate`（只接收截图文件名文本，不读文件），可集成到其他客户端
- 服务端防火墙需放行 8080 入站，否则其他机器连不上

## 资源占用（实测）

- 启动参数 `-Xmx128m -XX:+UseSerialGC`（`run.bat`），**进程总占用约 133MB，堆实际使用约 24MB**
- 无数据库、无外部缓存；地图数据为启动时载入的 JSON（约 1.4MB）
- 截图目录监听只比较目录修改时间 + 读取**文件名**，不读取图片内容

## 目录说明

```
data/maps.json          外部地图数据（优先于 jar 内置，更新后重启即可生效）
data/config.json        运行时配置（截图目录/热键，前端设置面板写入）
data/players.json       多人联机玩家位置（服务端自动维护）
static/                 外部前端文件（优先于 jar 内置，改完刷新浏览器即可）
overlay/                Electron 游戏内悬浮窗（start.bat 启动）
tools/fetch_wiki_data.py  重新抓取 wiki 底图/标点/标定
tools/test_locate.py      定位精度测试（需服务已启动）
```

## 数据来源与致谢（仅限个人本地使用）

- 地图底图 / 标点 / 坐标标定：[逃离塔科夫中文 Wiki](https://www.eftarkov.com/)
- 截图文件名解析与标定结构参考：eftarkov.com `interactive-map.js`、
  [TarkyMappy](https://github.com/snowbizzon/TarkyMappy)、
  [Tarkov_webmap](https://github.com/Re5pawnn/Tarkov_webmap)

## API

- `GET /api/maps` — 地图列表
- `GET /api/maps/{id}` — 地图详情（楼层 + 标点）
- `POST /api/locate` — `{"filename": "截图文件名", "mapId": "可选，锁定地图"}` → 坐标/楼层/朝向/候选地图
- `GET /api/locate/latest` — 监听到的最新定位（自动定位轮询用）
- `POST /api/locate/scan` — 立即扫描一次截图目录
- `GET /api/players` — 全部玩家最新位置（多人联机同步用，前端每 2s 轮询）
- `POST /api/players/locate` — 上报自己的位置 `{"id","mapId","floor","x","y","arrowAngle","gameX","gameY","gameZ"}`
- `GET /api/config` — 运行时配置（截图目录 / 悬浮窗热键）
- `POST /api/config` — 保存配置（截图目录变更会立即重启监听）
- `POST /api/config/detect-screenshots` — 自动识别截图目录候选

## 测试

```bash
python tools/test_locate.py     # 需服务运行在 localhost:8080
```

- `locked`（锁定地图）：世界坐标→像素变换精度 + 楼层判定，验收线 60px
- `auto`（跨图识别）：真实地图是否进入候选前三
- `nearest-marker validation`：全部有世界坐标数据的地图，撤离点变换后是否落在 wiki 标点附近
