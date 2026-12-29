# Как работает аддон / How the addon works

Аддон `gravity_climb_create`: связывает ядро Gravity Climb API с Create и Create Aeronautics (Sable).
The `gravity_climb_create` addon connects the Gravity Climb API core with Create and Create Aeronautics (Sable).

> Версия аддона 0.10.0 (код как в 0.9.33), сверено с кодом 27.12.2026. / Addon version 0.10.0 (the code is the same as in 0.9.33), checked against the code on 2026-12-27.

Общая карта файлов / Map of all files: [FILE_MAP.md](FILE_MAP.md)

## 1. Коротко / In short

**RU.** Ядро ничего не знает о Create и Sable. Оно знает только «движущуюся поверхность» (`MovingSurface`): у неё есть блоки,
она умеет переводить точку из мира в свои координаты и обратно. Аддон делает три вещи:

1. **Вызывает** готовые методы чужих модов: где постройка, как повёрнута, какие у неё блоки.
2. **Перехватывает** чужой код там, где он спорит с нами о том, кто везёт и толкает игрока.
3. **Добавляет** своё: повёрнутый хитбокс, катание по ленте, ровную плиту на наклонной ленте.

Чужой код мы не копируем: только вызываем его или встраиваемся в него во время игры.

**EN.** The core knows nothing about Create or Sable. It only knows a "moving surface" (`MovingSurface`): something that has
blocks and can convert a point between the world and its own coordinates. The addon does three things: it **calls** methods of
other mods, **intercepts** their code where it argues with us about who carries and pushes the player, and **adds** its own
features. No foreign code is copied: we only call it or hook into it at run time.

```
Create ──┐                                      ┌── ClimbLogic (лазание / climbing)
         ├─► аддон / addon ─► MovingSurface ─► ядро / core
Sable ───┘                                      └── повёрнутый хитбокс / turned hitbox
```

## 2. Запуск / Startup

| Файл / File | Что делает | What it does |
|---|---|---|
| `GravityClimbCreate` | Смотрит, какие моды установлены, и подключает только нужное. Делает это после загрузки Create (`FMLCommonSetupEvent`): раньше игра иногда падала при запуске | Checks which mods are installed and connects only what is needed. Runs after Create has loaded (`FMLCommonSetupEvent`): earlier the game sometimes crashed at startup |
| `mixin/CompatMixinPlugin` | Включает перехваты, только если нужный мод установлен | Applies the hooks only if the needed mod is installed |

Без Sable и Aeronautics аддон должен работать с одним Create.
Without Sable and Aeronautics the addon must still work with Create alone.

## 3. Что вызываем у других модов / What we call in other mods

### Create

| Класс Create / Create class | Что берём / What we use | Зачем | Why |
|---|---|---|---|
| `AbstractContraptionEntity` | `toLocalVector`, `toGlobalVector` | Перевести точку: мир ↔ штука, в том числе между тиками | Convert a point: world ↔ contraption, also between ticks |
| `AbstractContraptionEntity` | `getAnchorVec`, `getPrevAnchorVec` | Плавная отрисовка игрока между тиками | Smooth drawing of the player between ticks |
| `AbstractContraptionEntity` | `reverseRotation` | Повернуть коробку игрока под соседнюю штуку (`RotatedOBB`) | Turn the player's box to fit a neighbouring contraption (`RotatedOBB`) |
| `AbstractContraptionEntity` | `getContraption` | Взять саму постройку; пусто - штука ещё не собрана | Get the structure itself; empty - not assembled yet |
| `Contraption` | `getBlocks`, `isHiddenInPortal` | Узнать блоки штуки и их коллизию | Get the contraption's blocks and their collision |
| `OrientedBB`, `Matrix3d` | сами классы / the classes | Основа для нашей повёрнутой коробки | The base of our turned box |
| `BeltBlock`, `BeltSlope` | `SLOPE`, `HORIZONTAL_FACING` | Понять, какая лента (ровная, наклонная, вертикальная, на боку) и куда она поднимается | Tell the kind of belt (flat, sloped, vertical, on its side) and which way it rises |
| `BeltBlockEntity` | `getBeltMovementSpeed`, `getMovementFacing` | Скорость и направление ленты | Belt speed and direction |

### Sable (Create Aeronautics)

Корабль у Sable называется `SubLevel`. Его блоки лежат в том же мире, но очень далеко, а показан он со сдвигом и поворотом.
Sable calls a ship a `SubLevel`. Its blocks lie in the same world, very far away; the ship is shown shifted and rotated.

| Класс Sable / Sable class | Что берём / What we use | Зачем | Why |
|---|---|---|---|
| `SubLevelContainer` | `getContainer`, `queryIntersecting` | Найти корабли рядом с игроком | Find ships near the player |
| `SubLevelContainer` | `getSubLevel(UUID)` | Найти корабль по номеру: сеть, чужие игроки | Find a ship by id: networking, other players |
| `SubLevel` | `logicalPose`, `lastPose`, `isRemoved` | Где корабль, как повёрнут, существует ли ещё | Where the ship is, how it is turned, whether it still exists |
| `SubLevel` | `getLevel`, `getUniqueId` | Мир, где лежат блоки корабля; номер корабля для сети | The world where the ship's blocks lie; the ship's id for networking |
| `ClientSubLevelAccess` (Sable Companion) | `renderPose` | Плавная отрисовка игрока между тиками | Smooth drawing of the player between ticks |
| `Pose3d` / `Pose3dc` (Sable Companion) | `transformPosition`, `transformPositionInverse` | Перевести точку: мир ↔ корабль | Convert a point: world ↔ ship |
| `Pose3d` / `Pose3dc` (Sable Companion) | `scale` | Узнать, изменён ли размер корабля: на таком повёрнутого хитбокса нет | See whether the ship is scaled: there is no turned hitbox on such a ship |
| `BoundingBox3d` (Sable Companion) | сам класс / the class | Область вокруг игрока для поиска кораблей | The area around the player for the ship search |
| `SableCompanion` (Sable Companion) | `getContaining(Entity)` | Узнать, на каком корабле стоит штука Create | Find the ship a Create contraption stands on |
| `SableCompanion` (Sable Companion) | `getContaining(Level, Vec3i)` | Узнать, на каком корабле стоит блок наклонной ленты | Find the ship a block of a sloped belt stands on |
| `Sable.HELPER` | `getTrackingSubLevel` | Узнать, везёт ли Sable игрока сам | See whether Sable carries the player itself |
| `EntitySubLevelUtil` | `hasCustomEntityOrientation`, `getCustomEntityOrientation` | Только строка в F3: как Sable повернул игрока | Only a line in F3: how Sable has turned the player |
| `EntityMovementExtension` | `sable$getTrackingSubLevel`, `sable$setTrackingSubLevel`, `sable$setLastTrackingSubLevelID` | На сервере привязать игрока к кораблю; на своей стороне отвязать, пока двигает наш шаг, и привязать, когда он сошёл с корабля | On the server attach the player to the ship; on the own side detach him while our step moves him and attach when he has left the ship |

**Физика Sable: зоны тянут корабли (с 0.9.30, `ShipZones`) / Sable's physics: zones pull ships (since 0.9.30)**

| Класс Sable / Sable class | Что берём / What we use | Зачем | Why |
|---|---|---|---|
| `ForgeSablePrePhysicsTickEvent` | `getPhysicsSystem`, `getTimeStep` | Открытое событие Sable: сейчас будет шаг физики, и сколько он длится | Sable's public event: a physics step is about to run, and how long it is |
| `ForgeSablePostPhysicsTickEvent` | `getPhysicsSystem` | Шаг физики закончен: даём вторую часть толчка (с 0.9.31) | The physics step is done: we give the second part of the push (since 0.9.31) |
| `ServerSubLevelContainer` | `physicsSystem` | Узнать, какому миру принадлежит эта физика | Find which world this physics belongs to |
| `SubLevelPhysicsSystem` | закрытое поле / private field `pipeline` | Движок физики. Берём через отражение, это не открытая часть | The physics engine. Taken by reflection, it is not a public part |
| `PhysicsPipeline` | `applyLinearAndAngularImpulse` | Толкнуть корабль целиком, без вращения, и разбудить его | Push the whole ship without turning it, and wake it up |
| `PhysicsPipeline` | `getLinearVelocity` | Скорость корабля в мире: летит он или лежит (с 0.9.31) | The ship's speed in the world: whether it flies or lies (since 0.9.31) |
| `PhysicsPipeline` | `teleport` | Вернуть постройку на съезд вниз по стене зоны (с 29.12) | Return a structure by its creep down a zone's wall (since 29.12) |
| `ServerSubLevel` (он же / it is also `PhysicsPipelineBody`) | `getMassTracker` | Сам корабль на сервере и его масса | The ship itself on the server and its mass |
| `MassData` | `getMass`, `getCenterOfMass` | Масса - сила толчка; центр масс - в какой он зоне. Центр может быть пустым | The mass - how strong the push is; the centre of mass - which zone it is in. The centre may be empty |
| `SubLevelAccess` (Sable Companion) | `boundingBox` | Запасной центр, если центр масс вышел за корабль | A spare centre if the centre of mass got outside the ship |
| `Pose3dc` (Sable Companion) | `orientation` | Повернуть направление зоны под наклон корабля | Turn the zone's direction to match the ship's tilt |

**Как Sable считает гравитацию (выяснено 29.12) / How Sable computes gravity (found out on 29.12)**

- **Гравитация одна на всё измерение, а не своя у каждой постройки.** Физика получает её при запуске: `PhysicsPipeline.init`
  принимает гравитацию и сопротивление воздуха.
  **Gravity is one for the whole dimension, not separate for each structure.** The physics gets it at startup:
  `PhysicsPipeline.init` takes the gravity and the air drag.
- **Узнать её** можно методом `DimensionPhysicsData.getGravity` (пакет `dev.ryanhcode.sable.physics.config.dimension_physics`).
  Точку `pos` он принимает, но сейчас не использует: ответ одинаков для любого места. Сама физика спрашивает его без точки.
  **It can be read** with `DimensionPhysicsData.getGravity` (package `dev.ryanhcode.sable.physics.config.dimension_physics`). It takes a point `pos` but does not use it now: the
  answer is the same everywhere. The physics itself asks without a point.
- **Подменять ответ `getGravity` для зоны бесполезно:** постройка этого не почувствует. Почувствуют только те, кто
  передаёт точку: парящие блоки (`FloatingBlockController`) и катапульта Create (`EjectorBlockEntityMixin`).
  **Replacing the answer of `getGravity` for a zone is useless:** a structure will not feel it. Only the callers that pass a
  point will: floating blocks and the Create ejector.
- **Задать гравитацию одной постройке нечем:** в `PhysicsPipeline` и `PhysicsPipelineBody` такого метода не нашли, постоянной
  силы на весь шаг тоже. Есть только разовые толчки: `applyImpulse`, `applyLinearAndAngularImpulse`. Поэтому `ShipZones` не
  меняет гравитацию, а гасит её толчками для каждой постройки в зоне.
  **There is no way to set gravity for one structure:** no such method was found in `PhysicsPipeline` and
  `PhysicsPipelineBody`, nor a constant force for the whole step. There are only single pushes. So `ShipZones` does not change
  gravity, it cancels it with pushes for each structure in a zone.

**Сползание постройки по стене зоны / A structure sliding down a zone's wall**

- **Что видно:** зона тянет к стене, постройка лежит на ней и медленно едет вниз по миру. `before` не влияет.
  **What is seen:** a zone pulls to a wall, a structure lies on it and slowly moves down the world. `before` does not matter.
- **Причина (по расчёту):** толчок даётся на границе шага, а Sable тянет вниз понемногу внутри шага. Прижим к стене
  расходуется в начале шага, дальше трение не держит. Повторено на движке Rapier отдельно от игры.
  **The cause (by computation):** the push is given at the step's border, while Sable pulls down little by little inside the
  step. The pressing is used up at the start of the step, then friction does not hold. Reproduced on Rapier outside the game.
- **Починка (идея автора, `ShipZones.holdOnWall`, проверена в игре 29.12):** пока постройка лежит на стене зоны, каждый шаг
  возвращаем ровно тот съезд, который добавляет Sable, не больше: `0.5 * гравитация * время шага²`. Лишние толчки остаются.
  Возвращаем **местом** (`teleport`): то же через скорость на Rapier не помогло. Выключить: `hold` в `gravity_climb_create-server.toml`.
  **The fix (the author's idea, `ShipZones.holdOnWall`, tested in the game on 29.12):** while a structure lies on a zone's wall,
  each step we return exactly the creep Sable adds and no more: `0.5 * gravity * step time²`. Extra pushes stay. We return the
  **place** (`teleport`): doing the same through the speed did not help on Rapier. Turn off: `hold` in the same file.
- **Трение покоя (там же, проверено в игре 29.12):** после починки постройка еле заметно уходила вбок. На Rapier так и без
  нашей починки: погрешность трения копится. Всё, что медленнее `rest` (0.1 блока в секунду), считаем покоем и держим место.
  **Friction at rest (same place, tested in the game on 29.12):** after the fix a structure drifted sideways a little. On Rapier
  it does so without our fix too: the friction error adds up. Anything slower than `rest` (0.1 blocks per second) counts as rest.

**Игрока тянет по стене после вращающейся постройки / The player is pulled along a wall after a spinning structure**

- С вращающейся постройки жемчугом на обычную стену: прилип, но тянет вбок, даже если вращение остановить. На полу этого нет.
  From a spinning structure to an ordinary wall with a pearl: attached, but pulled sideways even if the spin is stopped. Not on the
  floor.
- **Причина (найдена 29.12 ловушкой в логе, идея автора):** поле Sable `sable$inheritedVelocity` в `LivingEntity`. Sable
  хранит в нём скорость покинутой постройки и прибавляет к каждому шагу, пока игрок не приземлится. Про стену он не знает.
  **The cause (found on 29.12 by a trap in the log, the author's idea):** Sable's field `sable$inheritedVelocity` in
  `LivingEntity`. Sable keeps the speed of the left structure there and adds it to every step until the player lands. It does not
  know about walls.
- **Починка (`sable/InheritedSpeed`, проверена в игре 29.12):** обнуляем поле через отражение: на обычной стене каждый тик, на
  постройке один раз, когда игрок за неё ухватился.
  **The fix (`sable/InheritedSpeed`, tested in the game on 29.12):** we zero the field by reflection: on an ordinary wall every tick,
  on a structure once, when the player has grabbed it.

> **Осторожно.** `EntityMovementExtension` - внутренняя часть Sable, в новой версии она может измениться. Тогда мод не
> упадёт: запишет предупреждение в лог и будет везти игрока сам.
>
> **Careful.** `EntityMovementExtension` is an internal part of Sable and may change in a new version. The mod will not crash:
> it logs a warning and carries the player by itself.

> **Правило.** Авторы Sable просят не давать их код нейросетям. Код Sable читает только человек, нейросеть получает от
> него названия и объявления методов.
>
> **Rule.** Sable's authors ask not to give their code to AI. Only a human reads it; the AI gets names and method declarations.

## 4. Что перехватываем / What we intercept

Все перехваты сейчас только в Create. В Sable мы пока не встраиваемся.
All hooks are currently in Create only. There are none in Sable yet.

| Наш файл / Our file | Место в Create / Place in Create | Как было | Как стало | Now, in English |
|---|---|---|---|---|
| `AbstractContraptionEntityMixin` | `AbstractContraptionEntity.canCollideWith` | Create толкал и сбрасывал игрока со стены штуки | С игроком, которого ведём мы, Create не сталкивается, и соседние штуки тоже. Кроме штуки на корабле с изменённым масштабом | Create does not collide with a player whom we move, neighbouring contraptions included. Except a contraption on a scaled ship |
| `ContraptionColliderMixin` | `ContraptionCollider.collideEntities`, вызов / call `getContactPointMotion` | Create вёз игрока вместе со штукой, и мы тоже: выходило вдвое | Для нашего игрока сдвиг от Create равен нулю | Create's shift is zero for our player, so he is not carried twice |
| `ContraptionColliderMixin` | там же / same place, `new OrientedBB(AABB)` | Коробка игрока ровная по миру и стоит на наклоне углом | Вместо неё подставляется наша, ровная по штуке | Our box, aligned to the contraption, replaces the world-aligned one |
| `BeltMovementHandlerMixin` | `BeltMovementHandler.transportEntity` | Лента тянула к середине и сбрасывала с края | С `/climb` перевозка Create выключена, везёт наш код | With `/climb` Create's transport is off, our code carries the player |
| `Matrix3dAccessor` | поля / fields `m00`-`m22` в / in `Matrix3d` | Задать любой поворот было нельзя | Можем записать свой поворот | Lets us write any rotation |

Мобов и предметы эти перехваты не трогают. Игроков без `/climb` - тоже, кроме подмены коробки: она нужна и при своей гравитации.
Если Create переименует метод, перехват просто не сработает, а игра запустится (`defaultRequire: 0`): ищи пропавшее поведение, а не вылет.

Mobs and items are not affected. Neither are players without `/climb`, except for the box replacement, which own gravity also uses.
If Create renames a method, the hook silently stops working and the game still starts (`defaultRequire: 0`): look for missing
behaviour, not for a crash.

## 5. Что добавляем сами / What we add

| Файл / File | Что делает | What it does |
|---|---|---|
| `contraption/CreateSurfaces` | Показывает ядру штуки Create как поверхности: мельницы, лифты, поршни, поезда, штуки на вагонетках. Список штук ведёт сам, по событиям NeoForge «сущность появилась / исчезла» | Shows Create contraptions to the core as surfaces: windmills, elevators, pistons, trains, minecart contraptions. Keeps its own list of them by the NeoForge events "entity joined / left" |
| `contraption/OnShip` | Штука Create, стоящая на корабле: точка переводится мир -> корабль -> штука и обратно. Так же стоит на корабле плита наклонной ленты. Только при `/climb` | A Create contraption standing on a ship: a point is converted world -> ship -> contraption and back. The slab of a sloped belt stands on a ship the same way. Only with `/climb` |
| `contraption/AlignedOBB` | Повёрнутый хитбокс для штуки, на которой стоит игрок | The turned hitbox for the contraption the player stands on |
| `contraption/RotatedOBB` | Тот же хитбокс для соседней штуки, на стыке двух. Только для своей гравитации без `/climb`: при `/climb` соседей считает ядро | The same hitbox for a neighbouring contraption, at a joint of two. Only for own gravity without `/climb`: with `/climb` the core handles neighbours |
| `belt/BeltSurfaceMotion` | Лента везёт игрока по любой грани, как колесо: сверху вперёд, с торца вниз, снизу назад. Лента, лежащая на боку, не везёт | A belt carries the player on any face like a wheel: forward on top, down the end, back underneath. A belt lying on its side does not carry |
| `belt/BeltSlopeSurfaces` | Наклонная лента для игрока - ровная плита, а не ступеньки. Плюс вставка на стыке двух наклонных лент и кубик на свободном конце (`Joint.cube`) | For the player a sloped belt is a flat slab, not steps. Also a bridge piece where two sloped belts meet and a cube at a free end (`Joint.cube`) |
| `AddonSettings` | Настройки аддона (с 29.12): в игре через список модов или `config/gravity_climb_create-server.toml` | The addon's settings (since 29.12): in the game through the mod list or `config/gravity_climb_create-server.toml` |
| `sable/InheritedSpeed` | Сбрасывает скорость, которую Sable хранит у игрока с прошлой постройки (с 29.12) | Drops the speed Sable keeps for the player from the previous structure (since 29.12) |
| `sable/ShipZones` | Зона гравитации в мире тянет сам корабль (с 0.9.30). Настройки: `config/gravity_climb_create-server.toml` | A gravity zone in the world pulls the ship itself (since 0.9.30). Settings: `config/gravity_climb_create-server.toml` |
| `sable/SableSurfaces` | Показывает ядру корабли Aeronautics как поверхности. С 0.9.23 ещё ищет ленту Create под ногами на корабле (`beltUnder`) и отдаёт её ход (`surfaceMotion`) | Shows Aeronautics ships to the core as surfaces. Since 0.9.23 also finds a Create belt underfoot on a ship (`beltUnder`) and gives its run (`surfaceMotion`) |

Настройки / Settings: `config/gravity_climb_belt.json`. Плита / slab: `halfThickness`, `offset`. Вставка / bridge: `bridge`, `bridgeOut`,
`bridgeWidth`, `bridgeExtra`. `endExtra` с 0.9.27 ни на что не влияет: на свободном конце теперь кубик. / Since 0.9.27 `endExtra` has no effect:
a free end is a cube now.
Файл перечитывается во время игры. The file is re-read while the game runs.

**Сетевые номера / Network types** (по ним другие клиенты узнают, на чём стоит игрок / tell other clients what a player stands on):
1 - штука Create / contraption, 2 - корабль Sable / ship, 3 - наклонная лента / sloped belt, 4 - вставка между лентами / belt bridge.

## 6. Кто за что отвечает / Who does what

| Вопрос / Question | Штука Create / contraption | Корабль Sable / ship |
|---|---|---|
| Кто находит поверхность? / Who finds the surface? | мы / us | мы / us |
| Кто сталкивает игрока с `/climb`? / Who collides a `/climb` player? | мы / us | мы / us |
| Кто везёт на стене и потолке? / Who carries on walls and ceilings? | мы / us | мы; к Sable игрок привязан только на сервере / us; the player is attached to Sable only on the server |
| Кто везёт на полу или палубе? / Who carries on the floor or deck? | мы / us | при `/climb` мы, иначе Sable / with `/climb` us, otherwise Sable |
| Кто тянет саму постройку в зоне гравитации? / Who pulls the structure itself in a gravity zone? | никто / nobody | мы, движет Sable / us, Sable moves it |
| Кто везёт по ленте с `/climb`? / Who carries along a belt with `/climb`? | - | мы / us |
| Повёрнутый хитбокс? / Turned hitbox? | да / yes | да, при `/climb` / yes, with `/climb` |

## 7. Повёрнутый хитбокс на кораблях / The turned hitbox on ships

**RU.** Sable сталкивает игрока с кораблём внутри ванильного движения (`Entity.move`). Наш шаг в координатах постройки
(`ClimbLogic.travelOnCarrier`) в ванильное движение не заходит: сам считает столкновения повёрнутой коробкой и сразу ставит игрока
на место. Поэтому при `/climb` столкновение Sable не участвует, и перехватывать его не нужно.

- **`/climb`, любая сторона корабля, и палуба тоже:** наш шаг, повёрнутый хитбокс.
- **Прыжок с палубы при `/climb`:** до приземления тоже считаем сами, той же коробкой (ядро, `DeckJump`). Для штук Create - так же.
  Медленная постройка везёт прыгнувшего с собой, быстро вращающаяся отбрасывает (`deckSpinLimit`, `spinThrow`).
- **Урон от падения при `/climb`:** сервер считает высоту относительно постройки под ногами (`DeckJump.serverFall`).
- **Штука Create на самом корабле при `/climb`** (с 0.9.22): тоже наша (`OnShip`). На корабле с изменённым масштабом она остаётся за Create.
- **Два корабля или две постройки Sable рядом, при `/climb`:** тем же расчётом, что две штуки Create: соседа считает ядро повёрнутой коробкой
  (`ClimbLogic.alignedBoxHitsWorld`), на его грань переводит `probe`. Проверено 27.12, в том числе на вращающихся.
- **Ленты Create на корабле при `/climb`** (с 0.9.23): горизонтальные и вертикальные везём сами, в координатах корабля.
  Наклонные (0.9.25-0.9.27; проверены 26-27.12) - та же ровная плита, что на земле, только стоит вместо блоков корабля (`MovingSurface.host`): ступеньки ленты
  из блоков корабля убираем, соседей у стыка продолжаем до угла (`SableShip.collectLocalBoxes`).
- **Конец наклонной ленты у вертикальной** (0.9.29, проверено 27.12): невидимая вставка закрывает щель и уступ, на земле так же
  (`BeltSlopeSurfaces.Joint.cube`). Выключается настройкой `bridge`. / The end of a sloped belt at a vertical one (0.9.29, tested): an
  invisible insert closes the slit and the ledge, the same on the ground. Turned off by the `bridge` setting.
- **Shift при `/climb`** (0.9.24): по кораблю медленно идём, край держит. Лента с Shift не везёт, через её торцы можно перекатиться, с боковин не
  сойти (`BeltSurfaceMotion.rollAxis`), на земле так же. На штуках Create с Shift стоим на месте.
- **Без `/climb`:** всё делает Sable, как раньше.
- **Своя гравитация без `/climb`:** Sable, обычный хитбокс, как раньше.
- **Уменьшенный или увеличенный корабль:** как раньше, без повёрнутого хитбокса.

Проверить, кто двигает игрока, можно в F3: `step: ours, turned hitbox` или `step: Sable`.

**Если на борту всё же дёргает,** значит, Sable двигает игрока ещё где-то. Тогда человеку надо найти в исходниках Sable, в папках
`entity_sublevel_collision`, метод, который сталкивает игрока с кораблём (только название и объявление).

**EN.** Sable collides the player with a ship inside vanilla movement (`Entity.move`). Our step in the structure's coordinates
(`ClimbLogic.travelOnCarrier`) never enters vanilla movement: it computes collisions with the turned box and places the player directly.
So with `/climb`, on any side and on the deck, Sable's collision takes no part and needs no hook. Own gravity without `/climb` and scaled
ships work as before, through Sable. A jump off a deck or a Create contraption is also computed by us (`DeckJump`): a slow structure
carries the jumper, a fast spinning one throws him off (`deckSpinLimit`, `spinThrow`); the server counts the fall height relative to the
structure underfoot. With `/climb` a Create contraption on a ship is ours too (`OnShip`, since 0.9.22); on a scaled ship it is left to Create.
With `/climb` flat and vertical Create belts on a ship are run by us (since 0.9.23). Sloped ones (0.9.25-0.9.27; tested) are the same flat
slab as on the ground, but it stands in place of the ship's blocks (`MovingSurface.host`). With Shift (0.9.24) the
player walks slowly on a ship and the edge holds; a belt does not carry, its ends can be rolled over, its sides hold (`BeltSurfaceMotion.rollAxis`),
the same on the ground. On Create contraptions with Shift he stands still. F3 shows who moves the player: `step: ours, turned hitbox` or `step: Sable`. If the player still
jerks on a side, Sable moves him somewhere else too: a human then has to find the colliding method in the `entity_sublevel_collision`
folders (name and declaration only).

## 8. Что сломалось - куда смотреть / What broke and where to look

Подробные строки (`Climb deck jump`, `Climb ship contraption`, `Climb ship zone`) выключены. Включить: галочки «Подробный лог» в настройках мода
(о прыжках - личная, о кораблях - в правилах мира); потом они в `latest.log`. Ошибки и предупреждения пишутся всегда.
The detailed lines (`Climb deck jump`, `Climb ship contraption`, `Climb ship zone`) are off. Turn them on with the "Detailed log" checkboxes in the
mod settings (jumps - the personal one, ships - the one in the world rules); then they are in `latest.log`. Errors and warnings are always written.

| Что видно | What you see | Файл / File |
|---|---|---|
| Проваливается или выталкивает на штуке Create | Falls through or is pushed out on a contraption | `ContraptionColliderMixin`, `AbstractContraptionEntityMixin`, `AlignedOBB` |
| Штука Create на корабле призрачная или дёргает | A Create contraption on a ship is a ghost or jerks | `OnShip`, `CreateSurfaces.find`; в логе ищи `Climb ship contraption` / look for `Climb ship contraption` in the log |
| Застревает на стыке двух штук или двух кораблей | Gets stuck at a joint of two contraptions or two ships | С `/climb` / with `/climb`: ядро / core, `ClimbLogic.probe`, `alignedBoxHitsWorld`, `slideAlongWorld`. Своя гравитация / own gravity: `RotatedOBB` |
| Прыжок с лифта, колонны или палубы не такой | A wrong jump off an elevator, a column or a deck | ядро / core: `DeckJump`; в логе ищи `Climb deck jump` / look for `Climb deck jump` in the log |
| Трясёт или застревает на наклонной ленте корабля | Shaking or getting stuck on a ship's sloped belt | F3: `belt slope`, `belt bridge`; `BeltSlopeSurfaces`, `SableSurfaces` (`collectLocalBoxes`, `hidesFace`), ядро / core: `ClimbLogic.probe` (`base`), `pushOutOfWorld` |
| Лента на корабле не везёт | A belt on a ship does not carry | `SableSurfaces.beltUnder`, `BeltSurfaceMotion.isFlatBelt`, ядро / core: `ClimbLogic.travelOnCarrier` |
| Лента не везёт или сбрасывает | A belt does not carry or throws off | `BeltSurfaceMotion`, `BeltMovementHandlerMixin` |
| Трясёт на наклонной ленте или на стыке лент | Shaking on a sloped belt or at a belt joint | `BeltSlopeSurfaces`, `gravity_climb_belt.json` |
| Сносит или дёргает на борту корабля | Slides off or jerks on a ship's side | `SableSurfaces`, ядро / core: `ClimbLogic.turnsHitbox`; в логе ищи `Sable ship` / look for `Sable ship` in the log |
| Зона не тянет корабль | A zone does not pull a ship | `ShipZones`; `enabled` в / in `gravity_climb_create-server.toml`; в логе ищи `gravity zones cannot pull`, а с подробным логом - `Climb ship zone` / look for these lines in the logs |
| Корабль в зоне тянет слишком сильно или слабо | A zone pulls a ship too hard or too weakly | `force`, `gravity` в / in `gravity_climb_create-server.toml` |
| Корабль в зоне дрожит, а при силе 0 всплывает или тонет | A ship shakes in a zone, or floats up or sinks at strength 0 | `before` в / in `gravity_climb_create-server.toml`: всплывает - меньше, тонет - больше / floats up - less, sinks - more |
| Сломалось после обновления Create | Broke after a Create update | Раздел 4: могли переименовать метод / Section 4: a method may have been renamed |
| Сломалось после обновления Sable | Broke after a Sable update | `SableSurfaces`, `EntityMovementExtension` |
| Лазание по штукам или кораблям не включилось | Climbing on contraptions or ships did not turn on | В логе должны быть / the log must have `Create found`, `Sable found` (`GravityClimbCreate`) |
| Игра падает без Create или без Sable | Crashes without Create or without Sable | `GravityClimbCreate`, `CompatMixinPlugin` |

Обновлять файл при каждом новом перехвате или новом чужом методе.
Update this file with every new hook or newly used foreign method.
