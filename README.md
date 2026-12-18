# CubeTale Magic · 方块传说魔法

[项目集合](https://github.com/XxttCrystal/CubeTale) · [安装与联动](https://github.com/XxttCrystal/CubeTale/blob/main/docs/INSTALL.md) · [开发指南](https://github.com/XxttCrystal/CubeTale/blob/main/docs/BUILD.md) · [MIT](LICENSE)

Minecraft **1.21.1** · NeoForge **21.1.264** · Java **21**

在 [Core](https://github.com/XxttCrystal/CubeTale-Core) 上实现可学习的法术、领域、射弹和训练假人。可以从火球术试起，再用环绕飞剑、生命绽放与地震观察不同的目标判定和持续效果。

**0.1.2** · `cube_magic_content` · 必需 Core 0.1.11 及其前置 Curios

## 第一次施法

在创造模式中用创造法术学习台学习法术，再用魔镜装入法术栏。默认按 R 打开轮盘，按 V 施法。按住左 Shift 滚动鼠标可以切换栏位。部分法术有多种法式，按 B 切换。

## 源码导览

- [法术注册](src/main/java/com/xxttcrystal/cube_magic_content/registry/ContentSpells.java)把法术 ID 与具体实现关联起来。
- [法术实现](src/main/java/com/xxttcrystal/cube_magic_content/spell)与[实体逻辑](src/main/java/com/xxttcrystal/cube_magic_content/entity)分别处理施法和世界中的持续行为。
- [训练假人](src/main/java/com/xxttcrystal/cube_magic_content/dummy)用于观察受击和伤害统计。
- [语言、贴图与音效](src/main/resources/assets/cube_magic_content)按资源 ID 与玩法代码配套。

## 从源码构建

先安装 Git 和 JDK 21。总仓库固定三个项目的配套提交，使用 Core 提供的 Gradle Wrapper 构建。

```sh
git clone --recurse-submodules https://github.com/XxttCrystal/CubeTale.git
cd CubeTale/Core
./gradlew -PcubeTaleSuite :content:assemble
```

Windows PowerShell 中将 `./gradlew` 换成 `.\gradlew.bat`。在同一目录运行 `./gradlew -PcubeTaleSuite exportPlayableMods` 可导出包含联动的 12 个 JAR。运行 `exportMinimumMods` 可另取最低配置。

产物为 `Magic/build/libs/cube_magic_content-0.1.2.jar`。开发客户端可运行 `./gradlew -PcubeTaleSuite :content:runClient`。

## 音色署名

生命绽放乐句使用 Frank Wen 的 FluidR3 GM 采样，经 [gleitz/midi-js-soundfonts](https://github.com/gleitz/midi-js-soundfonts) 预渲染后重新编排、混音。采样保留 [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/us/) 许可，详见 [随包署名](src/main/resources/assets/cube_magic_content/sounds/spell/credits.txt)。
