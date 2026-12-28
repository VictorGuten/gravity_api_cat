# Gravity Climb

Walk on walls and ceilings like a spider, change gravity in 6 directions and create gravity zones.
Minecraft 1.21.1, NeoForge.

[Русская версия ниже](#по-русски)

| Mod | Folder | What it does |
|---|---|---|
| **Gravity Climb API** | `core/` | Climbing, gravity, gravity zones and an API for other mods |
| **Gravity Climb: Create & Aeronautics** | `addon/` | Climbing on Create contraptions and belts and on Create Aeronautics (Sable) ships. Needs the core |

## Commands

| Command | What it does |
|---|---|
| `/climb` | Turn climbing on or off |
| `/gravity set direction <down\|up\|north\|south\|east\|west>` | Change the direction of your gravity |
| `/gravity set strength <0-10>` | Change its strength: 1 is normal, 0.165 is the Moon |
| `/gravity reset` | Back to normal |
| `/gravity zone add <name> <corner1> <corner2> <direction> [strength] [priority]` | Create a gravity zone (operators) |
| `/gravity zone show` | Show the zone borders |

Not supported yet: flying and water mobs, bosses and shulkers.

## Found a bug?

Open the **Issues** tab and press **New issue**. Please attach `latest.log` and list your mod versions. English and Russian are both fine.

## For mod developers

The API is one class: [`GravityClimbAPI`](core/src/main/java/com/catstope/gravityclimb/api/GravityClimbAPI.java).
[FILE_MAP.md](FILE_MAP.md) says which file does what, [ADDON_MAP.md](ADDON_MAP.md) explains how the addon works.

## Building

1. Install JDK 21. In `gradle.properties`, remove the line `org.gradle.java.home` or put the path to your JDK there.
2. Core: `gradlew :core:build`. The jar appears in `core/build/libs`.
3. The addon also needs jars of other mods, which are not in this repository. The paths and versions are in `addon/build.gradle`: Create and Sable, plus Ponder, Flywheel and Sable Companion, which are packed inside those two. Then run `gradlew :addon:build`.

## How it was made

The code was written with the help of the Claude AI. Idea, logic, in-game testing and icons: CatStope.

## License

[MIT](LICENSE), author: CatStope.

---

## По-русски

Ходьба по стенам и потолку, как у паука, смена гравитации в 6 направлениях и зоны гравитации. Minecraft 1.21.1, NeoForge.

- **Gravity Climb API** (`core/`) - ядро: лазание, гравитация, зоны и API для других модов.
- **Gravity Climb: Create & Aeronautics** (`addon/`) - аддон: лазание по постройкам и лентам Create и по кораблям Create Aeronautics (Sable). Нужно ядро.

Команды - в таблице выше. Пока не поддерживаются летающие и водные мобы, боссы и шалкеры.

**Нашли ошибку?** Откройте вкладку **Issues** и нажмите **New issue**. Приложите `latest.log` и напишите версии модов. Можно по-русски.

**Сборка.** Нужна JDK 21. В `gradle.properties` уберите строку `org.gradle.java.home` или впишите путь к своей JDK. Ядро: `gradlew :core:build`. Для аддона нужны ещё jar других модов, их пути и версии указаны в `addon/build.gradle`; потом `gradlew :addon:build`.

**Как сделан мод.** Код мода написан с помощью нейросети Claude. Идея, логика, проверка в игре и иконки - CatStope.

**Лицензия:** [MIT](LICENSE), автор CatStope.
