# Kizuna's Meridian Progression Addon

Minecraft 26.2 Fabric 的单机修炼内容与进度模块，当前实现残卷《炁脉札记》。

使用、构建、已完成范围与待协作接线见 [Wiki](docs/wiki/Home.md)。原创部分采用 PolyForm Noncommercial 1.0.0。

## 构建与测试

不需要维护者用的 kz 脚本。装好 JDK 25，把 [Kizuna-Meridian-Mod-Framework](https://github.com/Kizunad/Kizuna-Meridian-Mod-Framework) 和本仓克隆到同一个目录，在本仓目录运行：

```sh
python3 ../Kizuna-Meridian-Mod-Framework/scripts/siblings.py
./gradlew test
```

`siblings.py` 克隆缺的兄弟仓，并编好编译时要读的别的仓 JAR。GameTest、客户端验收和提 PR 的约定见[参与开发](https://github.com/Kizunad/Kizuna-Meridian-Mod-Framework/blob/main/CONTRIBUTING.md)。
