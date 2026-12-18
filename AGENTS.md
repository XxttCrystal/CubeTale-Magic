# Magic 协作守则

## 开工前先同步远端

1. 修改或清理任何文件前，先对总仓库及各相关子仓库执行 `git status -sb`，检查未跟踪文件、暂存区、当前分支、远端地址和未完成的 Git 操作。执行 `git fetch --prune --no-recurse-submodules origin`，对比本地与上游提交。使用 Fork 时核对并同步官方上游。
2. 工作区干净且可快进时，先在正确分支执行 `git pull --ff-only` 或合并刚取回的上游提交。总仓库先拉取 main，核验 `.gitmodules` 后按总仓锁定的提交同步子模块。不得为追子仓最新提交而擅改组合。独立工作分支须检查并合入对应上游的最新变更，不在分离的 HEAD 上开发。
3. 有分叉或冲突时先保护本地成果，逐项对照双方差异，在正确的工作分支合并，解决冲突并完成合并后才能继续开发。核对 `git diff --name-only --diff-filter=U` 为空，检查 `git diff --check` 和暂存差异，按影响范围验证结果。不得强制覆盖、自动丢弃或隐藏本地工作。远端不可达、分支归属不明或业务冲突无法判断时，报告阻塞并等待处理，禁止带冲突开工。

## 本仓库

魔法内容依赖核心库。将角色专属逻辑留在超维救援。
阅读本仓库 README 和[总仓构建说明](https://github.com/XxttCrystal/CubeTale/blob/main/docs/BUILD.md)。通过协作助手接入时，同时读取总目录 .cubetale/CubeTale.md，开工先执行 status 和 sync。保留旧版助手备份中的个人约定，仅在确认个人工作已妥善保存后切换基线。

## 选择仓库与目录

总仓库只负责文档、兼容版本、清单和子模块指针。三份代码独立提交。查现有注册和同类实现，先找实际资源引用，再决定文件归属。新增资源与对应 Java 功能放同一项目。缺少决定性信息时才询问。

| 子项目 | 职责 | Java 根包 | 默认资源命名空间 |
| --- | --- | --- | --- |
| Core | 复用引擎、注册表、接口、施法管线、属性、伤害、通用 UI | `com.xxttcrystal.cube_tale_magic_lib` | `cube_tale_magic_lib` |
| Magic | 正式通用法术、射弹、领域、训练假人和魔法内容 | `com.xxttcrystal.cube_magic_content` | `cube_magic_content` |
| DimensionalRescue | 超维救援选角、角色专属功能与装备、行迹、怪物变体、菜单 | `com.xxttcrystal.cube_tale_dimensional_rescue` | `cube_tale_dimensional_rescue` |

- Java 放 `<模块>/src/main/java/<包名按斜杠拆分>/`。客户端类按项目惯例放 client，公共注册和服务端逻辑不能引用仅客户端可用的类型。运行时资源放 `<模块>/src/main/resources/assets/<命名空间>/`，数据放 `src/main/resources/data/<命名空间>/`。注册元数据在 `src/main/templates/`。启动窗口专用代码沿用 `DimensionalRescue/src/earlyWindow/`。
- Core 不能反向依赖 Magic 或超维救援。Magic 只能依赖 Core 及声明的第三方依赖。超维救援可依赖前两项。已有跨命名空间资源留在原位置，核对所有模块里的同路径文件，禁止复制覆盖。例外包括 Core 下已有的 `assets/cube_magic_content/`，以及 `minecraft`、`curios` 和 `neoforge` 的补充数据。
- 调试与烟测分别放现有 debug、debugTools、smokeTest 源集，不能写进正式包。资源任务默认只改资源。不要顺带更改玩法、版本、许可、构建脚本、CI、子模块指针。涉及属性时先查定义和结算，复用并请用户确认。涉及伤害时核对已有类型、树分支及逐项穿透规则后再实施。

### 允许同步的资源

- 常规资源只取本次成品及其直接配套文件。白名单包括同模块自有命名空间下的 textures 中的 PNG 和同名 .png.mcmeta，models、blockstates、lang、particles、player_animations 中的 JSON，sounds 中的 OGG 和根级 sounds.json。逐项核对资源 ID、引用和必要的中英语言文件。整体跨项目修改拆分提交。
- 原版覆盖、跨命名空间、着色器、数据包、脚本、Java、二进制网格和动作、删除、重命名、特殊目录单独审查。资源助手默认拦截。只有任务明确要求、确属必需并核实来源时，按专项任务单独提交，记录差异及影响。不要放宽过滤器来迁就单个文件。
- 源稿、.bbmodel、PSD、工程文件、参考图、预览、录屏和中间产物默认保留在总目录 `.cubetale/drafts/`。禁止上传凭据、个人路径、第三方素材原件、无分发权的资源、第三方 JAR、缓存、运行目录、存档、安装包、日志和个人设置。已有署名与第三方许可须保留。
- 贴图先查实际使用位置和同类原图。新画默认自适应分轮审图。纯改色保持逐像素透明度与轮廓，局部修改保持蒙版外 RGBA。分别查看 1×、最近邻放大和游戏实际显示。模型另查导出尺寸、逐面 UV、接缝、镜像、共用区域、握持与动画。现有 UV 不擅自重新排布。脚本校验、预览、实机分开汇报。

## 验证与提交

使用 JDK 21。开发使用独立的 `codex/<主题>` 分支，复用当前任务已有分支。按改动做专项检查，客户端默认可见，尊重本次测试范围。修改组合后在 Core 导出两套 JAR，在总目录执行 `python verify.py`。区分构建、自动检查和实机验证。只提交本次任务明确涉及的文件。获得上传授权后再推送，协作者默认通过个人 Fork 和草稿 PR 交付。
