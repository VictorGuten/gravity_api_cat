# Карта файлов / File map

Какой файл за что отвечает. Версия 0.9.11, 26.12.2026.
Which file does what. Version 0.9.11, 26.12.2026.

- Ядро / core: `core/src/main/java/com/catstope/gravityclimb/`
- Аддон / addon: `addon/src/main/java/com/catstope/gravityclimb/create/`

## Как искать поломку по логу / How to find a problem in the log

1. Найди в `latest.log` первую ошибку, где есть `com.catstope.gravityclimb`. Строка вида `at com.catstope.gravityclimb.climb.ClimbLogic...(ClimbLogic.java:123)` значит: папка `climb`, файл `ClimbLogic`, строка 123.
   Find the first error in `latest.log` that contains `com.catstope.gravityclimb`. A line like the one above means: folder `climb`, file `ClimbLogic`, line 123.
2. Игра вылетает при запуске, а рядом с именем файла `...Mixin` написано `Mixin apply failed` или `InjectionError`: вставка не встроилась, чаще всего из-за другого мода.
   The game crashes on startup and `Mixin apply failed` or `InjectionError` stands next to a `...Mixin` file name: the mixin was not applied, most often because of another mod.
3. Строки `Gravity Climb API loaded` в логе нет: мод не дошёл до конца запуска, смотри ошибки выше.
   There is no `Gravity Climb API loaded` line: the mod did not finish starting, look at the errors above.
4. Номера строк в логе относятся к той версии кода, из которой собран мод.
   Line numbers in the log belong to the version of the code the mod was built from.

## Что сломалось / What is broken

| Что видно | What you see | Куда смотреть / Where to look |
|---|---|---|
| Камера наклонена не так | The camera is tilted wrong | `ClimbLogic`, `CameraMixin`, `CalmView` |
| Срывается со стены или не прилипает | Falls off a wall or does not stick | `ClimbLogic`, `Settings` (раздел / section physics) |
| Застревает, хитбокс стоит не так | Gets stuck, the hitbox is wrong | `EntityMixin`, `ClimbLogic` |
| Прыжок со стены | Wall jump | `WallJump`, `ClimbLogic` |
| Упал со стены после перезахода | Fell off the wall after rejoining | `PlayerMixin`, `ClimbState`, `ClimbEvents`, `ClimbNetwork` |
| Сервер откатывает назад или выкидывает | The server rolls back or kicks | `ServerGamePacketListenerImplMixin` |
| Другие игроки видят меня криво | Other players see me wrong | `ClimbNetwork`, `ClimbClientEvents` |
| Другие видят меня лежащим | Others see me lying | `PlayerMixin` (`poseFits`), `ClimbNetwork` (`pose`) |
| У меня не идут ноги у других | My legs do not move for others | `LivingEntityMixin` (`remoteLegs`), `ClimbEvents` (`legs`) |
| Урон от падения | Fall damage | `ClimbEvents`, `ServerPlayerMixin`, `OwnDown` |
| Магма, слизь, лёд под ногами | Magma, slime, ice underfoot | `UnderFeet` |
| Зона гравитации не действует | A gravity zone does not work | `GravityZones` (игроки / players), `GravityField` (остальное / the rest) |
| Моб не идёт к игроку на стене | A mob does not walk to a player on a wall | `MobAim`, `MobPathMixin`, `EntityTrackerMixin` |
| Моб странно ходит по стене | A mob walks strangely on a wall | `MobGravity`, `MobPaths`, `MoveControlMixin` |
| Стрела или предмет летит не туда | An arrow or an item flies the wrong way | `ProjectileMixin`, `PlayerMixin`, `GravityField` |
| Прицел выбирает не тот блок | The crosshair picks a wrong block | `ClimbPick` |
| Лодка, вагонетка | Boat, minecart | `VehicleGravity`, `BoatMixin`, `AbstractMinecartMixin` |
| Огонь нарисован не так | Fire is drawn wrong | `EntityRenderDispatcherMixin` (тело / body), `ScreenEffectRendererMixin` (экран / screen) |
| Штуки Create | Create contraptions | `CreateSurfaces`, `ContraptionColliderMixin` |
| Ленты Create | Create belts | `BeltSurfaceMotion`, `BeltSlopeSurfaces` |
| Корабли Aeronautics | Aeronautics ships | `SableSurfaces` |

## Запуск и настройки / Startup and settings

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `GravityClimb` | Включает мод: подключает сеть и настройки, пишет в лог «Gravity Climb API loaded» | Starts the mod: connects networking and settings, logs "Gravity Climb API loaded" |
| `Settings` | Все настройки из меню мода и файлов toml, их пределы | All settings from the mod menu and the toml files, with limits |
| `Config` | Одно число: ширина обычного игрока, «линейка» для больших и маленьких моделей | One number: normal player width, the "ruler" for big and small models |
| `client/GravityClimbClient` | Кнопка настроек в списке модов | The settings button in the mod list |

## Лазание и гравитация игрока / Climbing and player gravity

Папка / folder: `climb/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `ClimbLogic` | Мозг: ищет поверхность, двигает игрока, прыжок, поворот рамки, высота глаз, движение вместе с постройкой | The brain: finds the surface, moves the player, jumping, turning the frame, eye height, riding with structures |
| `ClimbState` | Память одного игрока: рамка, прилип ли, ось хитбокса, гравитация; сохранение в файл | Memory of one player: frame, attached or not, hitbox axis, gravity; saving to the file |
| `ClimberAccess` | Функция «отдай память этого игрока» | The "give me this player's memory" function |
| `ClimbEvents` | События игры: тик игрока, урон от падения, жемчуг, вход в мир, смерть, портал | Game events: player tick, fall damage, ender pearl, login, death, portal |
| `GravityLogic` | Своя гравитация игрока: направление, сила, полёт и плавание по её оси, пустота в небе | The player's own gravity: direction, strength, flying and swimming along its axis, the void in the sky |
| `WallJump` | Прыжок со стены: полёт в том же положении и приземление ногами | Wall jump: flying in the same pose and landing on the feet |
| `DebugLog` | Подробный лог, включается в настройках мода | The detailed log, turned on in the mod settings |
| `DeckJump` | Прыжок с корабля Aeronautics или штуки Create при `/climb`: полёт в её координатах, отбрасывание с вращающейся | A jump off an Aeronautics ship or a Create contraption with `/climb`: the flight is in its coordinates, a throw off a spinning one |
| `CameraSpring` | Плавная камера: модель поворачивается сразу, камера догоняет (защита от укачивания) | The smooth camera: the model turns at once, the camera catches up (motion sickness protection) |
| `CalmView` | Спокойная камера на ступеньках, когда плавная камера выключена | Calm camera on stairs when the smooth camera is off |
| `UnderFeet` | Блок под ногами на стене и потолке: магма, слизь, лёд, песок душ | The block underfoot on walls and ceilings: magma, slime, ice, soul sand |
| `OwnDown` | Предметы и правила по своему «низу»: трезубец, хорус, дождь, высота падения | Items and rules along the player's own "down": trident, chorus fruit, rain, fall height |
| `SurfaceProbe` | Откуда брать блоки вокруг игрока | Where the blocks around the player come from |
| `SurfaceMotions` | Место, где аддоны сообщают о блоках, которые везут игрока (ленты) | Where addons register blocks that carry the player (belts) |
| `MovingSurface` | Что должна уметь движущаяся постройка (список требований) | What a moving structure must be able to do (interface) |
| `MovingSurfaces` | Список построек рядом и общая математика для них | The list of nearby structures and shared math for them |

## Зоны, мобы, лодки / Zones, mobs, boats

Папка / folder: `zone/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `GravityZone` | Одна зона: область, направление, сила, приоритет | One zone: area, direction, strength, priority |
| `GravityZones` | Все зоны измерения: хранение в мире, выбор зоны для игрока, рассылка | All zones of a dimension: saving with the world, choosing one for a player, sending to clients |
| `GravityField` | Гравитация предметов, стрел, снарядов, опыта, динамита, песка | Gravity of items, arrows, projectiles, experience, TNT, sand |
| `VehicleGravity` | Поворот лодок, вагонеток и мобов к своему «полу», место пассажира | Turning boats, minecarts and mobs to their "floor", the rider's seat |
| `MobGravity` | Как моб ходит и прыгает по стене или потолку | How a mob walks and jumps on a wall or ceiling |
| `MobPaths` | Поиск пути моба по стене и потолку | Mob pathfinding on walls and ceilings |
| `TurnedRegion` | Повёрнутая картинка мира для поиска пути | A turned picture of the world for pathfinding |
| `MobAim` | Куда мобам идти и смотреть, если игрок на стене | Where mobs walk and look when the player is on a wall |
| `CloudFlow` | Как облако зелья растекается в зонах | How a potion cloud spreads in zones |

## Команды, сеть, для других модов / Commands, network, for other mods

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `command/ClimbCommand` | Команда /climb | The /climb command |
| `command/GravityCommand` | Команда /gravity | The /gravity command |
| `command/ZoneCommand` | Команда /gravity zone | The /gravity zone command |
| `network/ClimbNetwork` | Все сообщения между игроком и сервером | All messages between the client and the server |
| `api/GravityClimbAPI` | Функции для авторов других модов | Functions for authors of other mods |

## Картинка и прицел / Drawing and aiming

Папка / folder: `client/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `ClimbClientEvents` | Поворот модели игрока и движение вместе с постройкой в конце тика | Turning the player model and moving with a structure at the end of a tick |
| `ClimbPick` | Какой блок под прицелом, пока висишь на стене | Which block is under the crosshair while on a wall |
| `ClimbDebugRenderer` | Строки [Climb] на F3 и линии на F3+B | The [Climb] lines on F3 and the vectors on F3+B |
| `ZoneRenderer` | Фиолетовый контур зон | The purple outline of zones |
| `VehicleTurn` | Повёрнутая картинка лодки и вагонетки | The turned picture of a boat and a minecart |
| `LeashRope` | Поводок повёрнутого моба виден с любой стороны | The leash of a turned mob is visible from any side |
| `CloudParticles` | Частицы облака зелья в зоне | Potion cloud particles in a zone |
| `HandSway` | Рука от первого лица не дрожит на вращающейся постройке | The first-person hand does not tremble on a spinning structure |
| `GuiEntityRender` | Пометка «рисуется инвентарь», чтобы модель там стояла ровно | The "drawing the inventory" flag, so that the model stands straight there |

## Вставки в игру: игрок / Mixins: player

Папка / folder: `mixin/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `PlayerMixin` | Хранит память игрока и сохраняет её; позы, бросок предметов, Shift на краю | Holds and saves the player's memory; poses, throwing items, sneaking at an edge |
| `EntityMixin` | Настоящие глаза, взгляд и хитбокс игрока на стене; удушье в блоке | Real eyes, look and hitbox of a player on a wall; suffocation in blocks |
| `LivingEntityMixin` | Подключает нашу ходьбу и прыжок, лестницы, поворот тела | Connects our walking and jumping, ladders, body turning |
| `LivingEntityAccessor` | Узнаёт, зажат ли прыжок | Reads whether jump is held |
| `ServerPlayerMixin` | Урон от падения по оси своей гравитации | Fall damage along the axis of own gravity |
| `ServerGamePacketListenerImplMixin` | Проверки сервера: чтобы не откатывал и не выкидывал за «полёт» | Server checks: no rollback and no kick for "flying" |
| `InteractReachMixin` | Сервер: дотягивается ли игрок до цели на постройке | Server: whether the player reaches a target on a structure |
| `DirectionMixin` | Куда ставятся поршни, бочки, раздатчики | Which way pistons, barrels and dispensers are placed |
| `UseOnContextMixin` | Поворот табличек, сундуков, кроватей при установке со стены | Rotation of signs, chests and beds placed from a wall |
| `MapItemSavedDataMixin` | Стрелка игрока на карте | The player's arrow on a map |

## Вставки в игру: стрелы и броски / Mixins: arrows and throwing

Папка / folder: `mixin/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `ProjectileMixin` | Выстрел летит туда, куда игрок смотрит | A shot flies where the player looks |
| `AbstractArrowMixin` | Стрела вылетает от глаз | An arrow starts at the eyes |
| `ThrowableProjectileMixin` | Снежки, жемчуг, зелья вылетают от глаз | Snowballs, pearls and potions start at the eyes |
| `ProjectileUtilMixin` | Попадание по повёрнутому хитбоксу на постройке | Hits on the turned hitbox on a structure |
| `TridentItemMixin` | Рывок трезубца с Тягуном | The Riptide trident dash |
| `FishingHookMixin` | Бросок удочки со стены и в зоне | Casting a fishing rod from a wall and in a zone |
| `ThrownPotionMixin` | Кого задело взрывное зелье в зоне | Whom a splash potion hits in a zone |
| `AreaEffectCloudMixin` | Кого задело облако зелья в зоне | Whom a potion cloud touches in a zone |
| `ExperienceOrbMixin` | Опыт летит к игроку на стене | Experience flies to a player on a wall |

## Вставки в игру: предметы, песок, транспорт / Mixins: items, sand, vehicles

Папка / folder: `mixin/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `EntityZoneMixin` | Тяжесть, «земля» и поворот для всех, кроме игроков | Gravity, "ground" and turning for everything except players |
| `FallingThingsMixin` | Трение и отскок предметов, опыта, динамита на стене | Friction and bounce of items, experience and TNT on a wall |
| `FallingBlockMixin` | Стоящий песок и наковальня: пора ли падать | Standing sand and anvils: whether to start falling |
| `FallingBlockEntityMixin` | Летящий песок и наковальня: приземление | Flying sand and anvils: landing |
| `BoatMixin` | Лодка на стене: скольжение и вёсла | A boat on a wall: sliding and paddles |
| `BoatItemMixin` | Поставить лодку на стену | Placing a boat on a wall |
| `AbstractMinecartMixin` | Вагонетка без рельсов | A minecart off the rails |

## Вставки в игру: мобы / Mixins: mobs

Папка / folder: `mixin/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `LivingZoneMixin` | Ходьба, отбрасывание, зрение и всадник у мобов на стене | Walking, knockback, sight and riders of mobs on a wall |
| `MobMixin` | Достаёт ли моб до игрока, горение на солнце | Whether a mob reaches the player, burning in sunlight |
| `MobPathMixin` | Моб не теряет игрока на стене | A mob does not lose a player on a wall |
| `EntityTrackerMixin` | То же для пиглинов, вардена, хоглинов | The same for piglins, wardens, hoglins |
| `PathNavigationMixin` | Моб идёт по найденному пути на стене | A mob follows a path on a wall |
| `GroundPathNavigationMixin` | Цель пути опускается на «пол» моба | The path target is lowered to the mob's "floor" |
| `PathMixin` | Точки пути на нужной грани блока | Path points on the right face of a block |
| `PathfindingContextMixin` | Поиск пути не берёт чужие блоки из общей памяти игры | Pathfinding does not take wrong blocks from the shared cache |
| `WalkNodeEvaluatorMixin` | Высота плит и ступенек при поиске пути | Slab and stair height in pathfinding |
| `MoveControlMixin` | Куда мобу повернуть и когда прыгнуть | Where a mob turns and when it jumps |
| `LookControlMixin` | Моб смотрит игроку в глаза | A mob looks into the player's eyes |
| `BodyRotationControlMixin` | Тело моба поворачивается по ходу | The mob's body turns along its movement |
| `BlazeMixin` | Полёт ифрита | Blaze flight |
| `BlazeAttackGoalMixin` | Выстрел ифрита | Blaze shots |
| `BreezeWindChargeMixin` | Заряд вихря | The breeze's wind charge |
| `LlamaSpitMixin` | Плевок ламы | Llama spit |

## Вставки в игру: картинка / Mixins: drawing

Папка / folder: `mixin/client/`

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `CameraMixin` | Наклон и место камеры | Camera tilt and position |
| `CompassItemPropertyFunctionMixin` | Стрелка компаса на стене и потолке | The compass needle on walls and ceilings |
| `ClientPacketListenerMixin` | Заряд ветра отрывает от стены (`ClimbLogic.blowOff`) | A wind charge tears the player off a wall (`ClimbLogic.blowOff`) |
| `GameRendererMixin` | Включает наш поиск блока под прицелом | Turns on our search for the block under the crosshair |
| `LocalPlayerMixin` | Не выталкивать из стены; полёт и ныряние по своей гравитации | No pushing out of the wall; flying and sinking along own gravity |
| `EntityRenderDispatcherMixin` | Огонь на теле, хитбокс на F3+B, тень | Fire on the body, the F3+B hitbox, the shadow |
| `EntityRendererMixin` | Ник над головой, поводок повёрнутого моба | The name tag, the leash of a turned mob |
| `ScreenEffectRendererMixin` | Огонь на экране и «голова в блоке» | The fire overlay and the "head in a block" screen |
| `InventoryScreenMixin` | Модель в инвентаре стоит ровно | The model in the inventory stands straight |
| `FishingHookRendererMixin` | Леска и поплавок | The fishing line and the bobber |
| `ItemEntityRendererMixin` | Выброшенный предмет повёрнут к своему «полу» | A dropped item is turned to its "floor" |
| `BoatRendererMixin` | Рисует лодку повёрнутой | Draws a turned boat |
| `MinecartRendererMixin` | Рисует вагонетку повёрнутой | Draws a turned minecart |
| `ParticleAccessor` | Доступ к скрытым полям частиц | Access to hidden particle fields |

## Аддон: Create и Aeronautics / Addon: Create and Aeronautics

| Файл / File | За что отвечает | What it does |
|---|---|---|
| `GravityClimbCreate` | Включает аддон: подключает только то, что установлено (Create, Sable) | Starts the addon: connects only what is installed (Create, Sable) |
| `contraption/CreateSurfaces` | Штуки Create: мельницы, лифты, поезда | Create contraptions: windmills, elevators, trains |
| `contraption/OnShip` | Штука Create или наклонная лента, стоящая на корабле Aeronautics | A Create contraption or a sloped belt standing on an Aeronautics ship |
| `contraption/AlignedOBB` | Повёрнутый хитбокс для штуки, на которой стоишь | The turned hitbox for the contraption you stand on |
| `contraption/RotatedOBB` | Тот же хитбокс для соседней штуки (стык двух) | The same hitbox for the neighbouring contraption (a joint of two) |
| `belt/BeltSurfaceMotion` | Лента везёт игрока по любой грани | A belt carries the player on any face |
| `belt/BeltSlopeSurfaces` | Наклонная лента как ровная плита; файл gravity_climb_belt.json | A sloped belt as one flat slab; the gravity_climb_belt.json file |
| `AddonSettings` | Настройки аддона: меню в игре и файл gravity_climb_create-server.toml | The addon's settings: the in-game menu and the gravity_climb_create-server.toml file |
| `GravityClimbCreateClient` | Экран настроек аддона в списке модов | The addon's settings screen in the mod list |
| `sable/InheritedSpeed` | Сбрасывает скорость, которую Sable хранит у игрока с прошлой постройки | Drops the speed Sable keeps for the player from the previous structure |
| `sable/ShipZones` | Зоны гравитации тянут сами корабли, не дают им сползать по стене | Gravity zones pull the ships themselves and keep them from creeping down a wall |
| `sable/SableSurfaces` | Корабли Aeronautics (Sable) | Aeronautics ships (Sable) |
| `mixin/CompatMixinPlugin` | Включает вставки, только если нужный мод установлен | Applies mixins only if the needed mod is installed |
| `mixin/create/AbstractContraptionEntityMixin` | Create не мешает игроку висеть на стене штуки | Create does not disturb a player on a contraption's wall |
| `mixin/create/ContraptionColliderMixin` | Столкновения со штукой идут по повёрнутому хитбоксу | Contraption collisions use the turned hitbox |
| `mixin/create/BeltMovementHandlerMixin` | Лента Create не тянет игрока с /climb по-своему | The Create belt does not pull a player with /climb in its own way |
| `mixin/create/Matrix3dAccessor` | Доступ к числам поворота Create | Access to Create's rotation numbers |
