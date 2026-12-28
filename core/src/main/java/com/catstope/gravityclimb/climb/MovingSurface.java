package com.catstope.gravityclimb.climb;

import java.util.function.Consumer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Движущаяся поверхность: структура со своими локальными координатами, в которых её блоки стоят ровно
 * (штука Create, позже корабль Sable). Логика лазания ищет по ней поверхность в локальных координатах,
 * а нормаль и точку переводит обратно в мир. Если игрок прилип к такой поверхности, он каждый тик
 * сдвигается и поворачивается вместе с ней (см. ClimbLogic.carryWithSurface): мы запоминаем его точку
 * в локальных координатах структуры и смотрим, куда эта точка переехала в мире.
 * Объекты с одинаковой структурой должны быть равны (equals), чтобы узнавать «ту же самую» структуру.
 *
 * A moving surface: a structure with its own local coordinates in which its blocks stand straight (a Create contraption, a
 * Sable ship). The climbing logic looks for a surface on it in local coordinates and converts the normal and the point back
 * to the world. If the player is attached to such a surface, he is moved and turned together with it every tick (see
 * ClimbLogic.carryWithSurface): we remember his point in the structure's local coordinates and see where this point has
 * moved in the world. Objects with the same structure must be equal (equals), so that "the very same" structure can be
 * recognized.
 */
public interface MovingSurface {
    /**
     * Структура ещё существует (не разобрана, не выгружена).
     * The structure still exists (not disassembled, not unloaded).
     */
    boolean isValid();

    /**
     * Мировая точка -> локальные координаты структуры (текущая поза).
     * World point -> the structure's local coordinates (current pose).
     */
    Vec3 toLocal(Vec3 world);

    /**
     * Локальная точка -> мировая (текущая поза).
     * Local point -> world (current pose).
     */
    Vec3 toWorld(Vec3 local);

    /**
     * Передать в out коробки коллизий блоков структуры (в ЛОКАЛЬНЫХ координатах), пересекающие localArea.
     * Pass to out the collision boxes of the structure's blocks (in LOCAL coordinates) that intersect localArea.
     */
    void collectLocalBoxes(AABB localArea, Consumer<AABB> out);

    /**
     * Сама структура (сущность штуки и т.п.) - чтобы узнать её в чужом коде (миксины совместимости).
     * The structure itself (the contraption entity and so on) - to recognize it in foreign code (compatibility mixins).
     */
    Object owner();

    /**
     * Сетевой номер структуры, чтобы другие клиенты нашли ту же структуру у себя:
     * type - чья структура (1 - штука Create, 2 - корабль Sable), a/b - сам номер
     * (у штуки Create - id сущности, у корабля - UUID). null - передать нельзя.
     * Network id of the structure, so that other clients find the same structure on their side: type - whose structure (1 -
     * Create contraption, 2 - Sable ship), a/b - the id itself (entity id for a Create contraption, UUID for a ship). null -
     * cannot be sent.
     */
    NetKey netKey();

    /**
     * Сталкивает ли с этой структурой игрока сам её мод внутри ванильного движения (Sable - да).
     * Тогда нашу обрезку движения о её блоки не делаем: двойная обрезка только мешала бы.
     * Whether the structure's mod itself collides the player with it inside vanilla movement (Sable - yes). Then we do not
     * clip the movement against its blocks: double clipping would only get in the way.
     */
    default boolean collidesNatively() {
        return false;
    }

    /**
     * Везёт ли игрока вместе со структурой сам её мод (Sable «tracking»). Тогда положение игрока мы не трогаем,
     * иначе он ехал бы дважды (Sable двигает его позже нашего переноса в том же тике). Поворот камеры - наш.
     * Whether the structure's mod itself carries the player along with it (Sable "tracking"). Then we do not touch the
     * player's position, otherwise he would ride twice (Sable moves him after our carry in the same tick). Turning the
     * camera is ours.
     */
    default boolean carriesNatively(net.minecraft.world.entity.player.Player player) {
        return false;
    }

    /**
     * Сдвигает ли мод структуры игрока вместе с ней сам, даже без «tracking» (Sable - да: игрок, который касается
     * корабля, едет вместе с ним прямо внутри своего движения; проверено по F3: asked 0, moved = скорость корабля).
     * Тогда положение игрока мы не трогаем вообще, иначе он ехал бы дважды; поворот камеры остаётся нашим.
     * Whether the structure's mod moves the player along with it by itself even without "tracking" (Sable - yes: a player
     * touching a ship rides with it right inside his own movement; checked with F3: asked 0, moved = the ship's speed). Then
     * we do not touch the player's position at all, otherwise he would ride twice; turning the camera stays ours.
     */
    default boolean movesPlayerItself(net.minecraft.world.entity.player.Player player) {
        return carriesNatively(player);
    }

    /**
     * Везёт ли мод структуры игрока сам только по горизонтали (Sable без «tracking»: на борту полёт вперёд
     * передаётся, а подъём/спуск - нет, игрок съезжал со скоростью корабля). Тогда вертикальную часть сдвига
     * структуры добавляем мы.
     * Whether the structure's mod carries the player only horizontally (Sable without "tracking": on a ship's side forward
     * flight is passed on, but going up or down is not, and the player slid off at the ship's speed). Then we add the
     * vertical part of the structure's shift.
     */
    default boolean movesPlayerHorizontallyOnly(net.minecraft.world.entity.player.Player player) {
        return false;
    }

    /**
     * Насколько структура сдвинула точку мира за свой последний тик (прошлая поза -> текущая), или null,
     * если мод структуры этого не сообщает. Нужно, чтобы считать сдвиг не по своим вызовам переноса
     * (их два за тик, и корабль может двигаться между ними), а по тику самой структуры.
     * How far the structure moved a world point during its last tick (previous pose -> current one), or null if the
     * structure's mod does not report it. Needed to count the shift by the structure's own tick, not by our carry calls
     * (there are two per tick, and a ship may move between them).
     */
    /**
     * Попросить мод структуры самого везти игрока вместе с ней (Sable: привязать к кораблю, «tracking»),
     * пока он висит на её стене или потолке. По умолчанию ничего не делает.
     * Ask the structure's mod to carry the player along with it by itself (Sable: bind to the ship, "tracking") while he
     * hangs on its wall or ceiling. Does nothing by default.
     */
    default void holdPlayer(net.minecraft.world.entity.player.Player player) {
    }

    /**
     * Снять привязку из holdPlayer: игрок отпрыгнул от структуры и больше не едет на ней.
     * Без этого Sable ещё несколько тиков считал игрока «едущим» на корабле и сам сдвигал его - игрока «выстреливало».
     * По умолчанию ничего не делает.
     * Remove the binding made by holdPlayer: the player has jumped off the structure and no longer rides on it. Without this
     * Sable considered the player "riding" the ship for several more ticks and moved him itself - the player was "launched".
     * Does nothing by default.
     */
    default void releasePlayer(net.minecraft.world.entity.player.Player player) {
    }

    default net.minecraft.world.phys.Vec3 lastTickMoveAt(net.minecraft.world.phys.Vec3 world) {
        return null;
    }

    /**
     * Можно ли искать блок под крестовиной лучом в локальных координатах структуры (её блоки лежат в том же мире,
     * как у корабля Sable). У штук Create блоки хранятся внутри сущности - для них нельзя.
     * Whether the block under the crosshair can be searched for with a ray in the structure's local coordinates (its blocks
     * lie in the same world, as for a Sable ship). Create contraptions store blocks inside the entity - impossible for them.
     */
    default boolean pickableInLocal() {
        return false;
    }

    /**
     * Для F3: что о игроке думает сам мод структуры (например, «везёт ли Sable игрока сам»). null - нечего показать.
     * For F3: what the structure's mod itself thinks about the player (for example, "does Sable carry him by itself"). null
     * - nothing to show.
     */
    default String debugNative(net.minecraft.world.entity.player.Player player) {
        return null;
    }

    /**
     * Можно ли сталкивать прилипшего игрока с блоками этой структуры повёрнутым хитбоксом - коробкой, ровной
     * относительно самой структуры (а не осевой мировой). Нужно, чтобы на наклонённой структуре хитбокс лежал
     * на палубе/стене всей гранью, а не упирался углом. Структура должна уметь сталкивать игрока такой коробкой:
     * у штук Create это делают наш шаг и миксин в их столкновения; у кораблей Sable - только наш шаг при /climb
     * (ClimbLogic.turnsHitbox), в остальных случаях столкновения ведёт сам Sable.
     * Whether an attached player may collide with the blocks of this structure using the turned hitbox - a box straight
     * relative to the structure itself (not the axis-aligned world one). Needed so that on a tilted structure the hitbox
     * lies on the deck or wall with its whole face instead of resting on a corner. The structure must be able to collide the
     * player with such a box: for Create contraptions our step and our mixin into their collisions do it; for Sable ships -
     * only our step with /climb (ClimbLogic.turnsHitbox), in other cases Sable itself handles collisions.
     */
    default boolean alignsHitbox() {
        return false;
    }

    /**
     * 20.12 (наклонная лента, шаг 2): «виртуальная» поверхность, которая для нашей физики стоит на месте обычных
     * блоков мира (наклонная лента Create: в мире - ступеньки, для нас - ровная плита). Если true, блоки мира,
     * для которых replacesWorldBlock вернёт true, наша физика лазания не видит (ни поиск поверхности, ни столкновения
     * повёрнутого хитбокса, ни проверка места для поворота) - вместо них работают коробки самой поверхности.
     * A "virtual" surface that for our physics stands in place of ordinary world blocks (a sloped Create belt: steps in the
     * world, a flat slab for us). If true, our climbing physics does not see the world blocks for which replacesWorldBlock
     * returns true (neither the surface search, nor the collisions of the turned hitbox, nor the check of room for a turn) -
     * the boxes of the surface itself work instead of them.
     */
    default boolean replacesWorldBlocks() {
        return false;
    }

    /**
     * Этот блок мира заменён поверхностью (см. replacesWorldBlocks).
     * This world block is replaced by the surface (see replacesWorldBlocks).
     */
    default boolean replacesWorldBlock(net.minecraft.core.BlockPos pos) {
        return false;
    }

    /**
     * 26.12: чьи блоки заменяет эта поверхность (replacesWorldBlocks): null - блоки мира, иначе постройка (наклонная лента на корабле
     * стоит вместо блоков корабля).
     * Whose blocks this surface replaces (replacesWorldBlocks): null - world blocks, otherwise a structure (a sloped belt on a ship
     * stands in place of the ship's blocks).
     */
    default MovingSurface host() {
        return null;
    }

    /**
     * 26.12: грань с нормалью localNormal у коробки box этой постройки спрятана в наклонной плите (стык) - держаться за неё нельзя.
     * The face with the normal localNormal of this structure's box is hidden inside a sloped slab (a joint) - it cannot be held on to.
     */
    default boolean hidesFace(AABB box, Vec3 localNormal) {
        return false;
    }

    /**
     * 26.12: опора ли в области localArea наклонная плита, стоящая на этой постройке (для Shift у стыка).
     * Whether a sloped slab standing on this structure gives support in localArea (for sneaking at a joint).
     */
    default boolean slabSupports(AABB localArea) {
        return false;
    }

    /**
     * 21.12 (стык): поверхность, заменяющая блоки мира (наклонная лента), состыкована с соседним блоком (горизонтальная
     * лента, обычный блок), и точка world - у этого стыка. Тут обе поверхности сведены в ровный угол: блоки мира под
     * ней не видит и ванильное движение, а переход с одной на другую ведёт наша физика.
     * Joint: the surface replacing world blocks (a sloped belt) is joined to a neighbouring block (a horizontal belt, an
     * ordinary block), and the point world is at this joint. Here both surfaces are brought to an exact corner: vanilla
     * movement does not see the world blocks under it either, and our physics handles passing from one to the other.
     */
    default boolean nearJoint(Vec3 world) {
        return false;
    }

    /**
     * 21.12 (стык): грань с локальной нормалью localNormal спрятана под соседом (торец ленты у стыка) - на неё не переходим.
     * Joint: the face with the local normal localNormal is hidden under a neighbour (the end of a belt at a joint) - it must
     * not be stepped onto.
     */
    default boolean hiddenFace(Vec3 localNormal) {
        return false;
    }

    /**
     * 21.12 (6): за краем поверхности в сторону dir (её локальная ось) сразу продолжается соседняя (стык, вставка) -
     * Shift через такой край пускает; через свободный - нет.
     * Beyond the edge of the surface towards dir (its local axis) a neighbouring one continues right away (a joint, an
     * insert) - sneaking lets the player pass such an edge; a free edge does not.
     */
    default boolean edgeContinues(Vec3 dir) {
        return hiddenFace(dir);
    }

    /**
     * 21.12 (4): грань с мировой нормалью normal у коробки-продолжения box (collectJointBoxes) спрятана внутри этой
     * поверхности - держаться за неё нельзя.
     * The face with the world normal "normal" of the continuation box "box" (collectJointBoxes) is hidden inside this
     * surface - it cannot be held on to.
     */
    default boolean hiddenJointFace(AABB box, Vec3 normal) {
        return false;
    }

    /**
     * 21.12 (стык): продолжения соседних блоков до угла с поверхностью - коробки в МИРЕ, для физики обычные блоки.
     * Joint: continuations of neighbouring blocks up to the corner with the surface - boxes in the WORLD, ordinary blocks
     * for the physics.
     */
    default void collectJointBoxes(Consumer<AABB> out) {
    }

    /**
     * 21.12 (стык): чьим продолжением стал заменённый блок pos (соседняя лента/блок), или null.
     * Joint: whose continuation the replaced block pos has become (the neighbouring belt or block), or null.
     */
    default net.minecraft.core.BlockPos jointNeighbour(net.minecraft.core.BlockPos pos) {
        return null;
    }

    /**
     * 21.12: поверхность сама везёт прилипшего игрока вдоль своей грани (полотно наклонной ленты Create едет, хотя сама
     * плита неподвижна). Точка и нормаль грани - в ЛОКАЛЬНЫХ координатах, результат - сдвиг за тик, тоже в локальных,
     * вдоль грани. null - не везёт.
     * The surface itself carries an attached player along its face (the band of a sloped Create belt runs although the slab
     * itself does not move). The point and the face normal are in LOCAL coordinates, the result is the shift per tick, also
     * local, along the face. null - does not carry.
     */
    default Vec3 surfaceMotion(net.minecraft.world.entity.player.Player player, Vec3 localPoint, Vec3 localNormal) {
        return null;
    }

    /**
     * 26.12: можно ли в этой точке медленно идти с Shift (корабль и лента; лента с Shift не везёт). false - с Shift
     * игрок стоит на месте. Точка и нормаль - в локальных координатах.
     * Whether the player can walk slowly with Shift at this point (a ship and a belt; with Shift a belt does not carry). false - with Shift the player stands still. The point and the normal are in local coordinates.
     */
    default boolean sneakWalks(net.minecraft.world.entity.player.Player player, Vec3 localPoint, Vec3 localNormal) {
        return replacesWorldBlocks();
    }

    /**
     * 26.12: ось вращения ленты в этой точке (см. SurfaceMotions.Provider.rollAxis) в локальных координатах или null.
     * The axis of the belt at this point (see SurfaceMotions.Provider.rollAxis) in local coordinates, or null.
     */
    default Vec3 sneakRollAxis(net.minecraft.world.entity.player.Player player, Vec3 localPoint, Vec3 localNormal) {
        return null;
    }

    /**
     * Сетевой номер структуры.
     * Network id of a structure.
     */
    record NetKey(int type, long a, long b) {}

    /**
     * Для отрисовки между тиками (19.12): локальная точка -> мир по позе структуры на долю тика pt
     * (0 - поза прошлого тика, 1 - текущая), так же, как структуру рисует её мод. Нужна, чтобы игрок на быстро
     * вращающейся штуке рисовался на её дуге, а не на прямой между двумя тиками (на прямой он «нырял» в штуку).
     * null - структура так не умеет: игрока рисуем как раньше.
     * For drawing between ticks: local point -> world by the structure's pose at the tick fraction pt (0 - the pose of the
     * last tick, 1 - the current one), the same way its mod draws the structure. Needed so that a player on a fast spinning
     * contraption is drawn on its arc and not on the straight line between two ticks (on the line he "dived" into the
     * contraption). null - the structure cannot do this: the player is drawn as before.
     */
    default Vec3 toWorldAt(Vec3 local, float pt) {
        return null;
    }

    /**
     * Обратное к toWorldAt: мировая точка -> локальная по позе на долю тика pt. null - не умеет.
     * The reverse of toWorldAt: world point -> local one by the pose at the tick fraction pt. null - cannot do this.
     */
    default Vec3 toLocalAt(Vec3 world, float pt) {
        return null;
    }

    /**
     * Мировое направление -> локальное (только поворот).
     * World direction -> local (rotation only).
     */
    default Vec3 dirToLocal(Vec3 worldDir) {
        return toLocal(worldDir).subtract(toLocal(Vec3.ZERO));
    }

    /**
     * Локальное направление -> мировое (только поворот).
     * Local direction -> world (rotation only).
     */
    default Vec3 dirToWorld(Vec3 localDir) {
        return toWorld(localDir).subtract(toWorld(Vec3.ZERO));
    }
}
