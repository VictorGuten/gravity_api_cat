package com.catstope.gravityclimb.create.contraption;

import com.catstope.gravityclimb.climb.MovingSurface;
import java.util.function.Consumer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 26.12 (0.9.22): штука Create, которая стоит на корабле Aeronautics (вращающаяся колонна на палубе и т.п.).
 * Блоки корабля лежат в мире очень далеко, в его «участке», и штука живёт там же. Поэтому перевод точки идёт в два шага:
 * мир -> участок корабля -> координаты штуки, обратно - в обратном порядке. Повороты корабля и штуки складываются сами.
 * 26.12 (0.9.25): так же стоит на корабле плита наклонной ленты (BeltSlopeSurfaces): она неподвижна в его участке.
 * Блоки, номер для сети и сама сущность - от штуки (inner); привязка к Sable и масштаб - от корабля (ship).
 * Классов Create и Sable здесь нет, поэтому без Sable этот файл ничему не мешает.
 *
 * A Create contraption that stands on an Aeronautics ship (a spinning column on the deck and so on). The ship's blocks lie very
 * far away in the world, in its "plot", and the contraption lives there too. So a point is converted in two steps: world ->
 * the ship's plot -> the contraption's coordinates, and back in reverse order. The turns of the ship and of the contraption add
 * up by themselves. The blocks, the network id and the entity come from the contraption (inner); the binding to Sable and the
 * scale come from the ship (ship). The slab of a sloped belt (BeltSlopeSurfaces) stands on a ship in the same way: it is still in
 * the ship's plot. There are no Create or Sable classes here, so without Sable this file does no harm.
 */
public record OnShip(MovingSurface inner, MovingSurface ship) implements MovingSurface {
    /** Целы и штука, и корабль. / Both the contraption and the ship exist. */
    @Override
    public boolean isValid() {
        return inner.isValid() && ship.isValid();
    }

    /** Мир -> корабль -> штука. / World -> ship -> contraption. */
    @Override
    public Vec3 toLocal(Vec3 world) {
        return inner.toLocal(ship.toLocal(world));
    }

    /** Штука -> корабль -> мир. / Contraption -> ship -> world. */
    @Override
    public Vec3 toWorld(Vec3 local) {
        return ship.toWorld(inner.toWorld(local));
    }

    /** То же на долю тика, для плавной отрисовки. / The same at a tick fraction, for smooth drawing. */
    @Override
    public Vec3 toWorldAt(Vec3 local, float pt) {
        Vec3 plot = inner.toWorldAt(local, pt);
        return plot == null ? null : ship.toWorldAt(plot, pt);
    }

    /** Обратное к toWorldAt. / The reverse of toWorldAt. */
    @Override
    public Vec3 toLocalAt(Vec3 world, float pt) {
        Vec3 plot = ship.toLocalAt(world, pt);
        return plot == null ? null : inner.toLocalAt(plot, pt);
    }

    /** Блоки - у штуки. / The blocks are the contraption's. */
    @Override
    public void collectLocalBoxes(AABB localArea, Consumer<AABB> out) {
        inner.collectLocalBoxes(localArea, out);
    }

    /** Сущность штуки: по ней её узнают наши перехваты в Create. / The contraption entity: our Create hooks recognize it by this. */
    @Override
    public Object owner() {
        return inner.replacesWorldBlocks() ? this : inner.owner();
    }

    /** Плита наклонной ленты стоит вместо блоков корабля. / The slab of a sloped belt stands in place of the ship's blocks. */
    @Override
    public boolean replacesWorldBlocks() {
        return inner.replacesWorldBlocks();
    }

    /** См. replacesWorldBlocks. / See replacesWorldBlocks. */
    @Override
    public MovingSurface host() {
        return inner.replacesWorldBlocks() ? ship : null;
    }

    /** У стыка плиты с соседом; точка - в мире. / Near the slab's joint with a neighbour; the point is in the world. */
    @Override
    public boolean nearJoint(Vec3 world) {
        return inner.nearJoint(ship.toLocal(world));
    }

    /** Торец, спрятанный под соседом. / An end hidden under a neighbour. */
    @Override
    public boolean hiddenFace(Vec3 localNormal) {
        return inner.hiddenFace(localNormal);
    }

    /** Куда с Shift можно перекатиться. / Where Shift lets the player roll over. */
    @Override
    public boolean edgeContinues(Vec3 dir) {
        return inner.edgeContinues(dir);
    }

    /** Ход полотна - в координатах плиты, корабль на него не влияет. / The band's run is in the slab's coordinates, the ship does not affect it. */
    @Override
    public Vec3 surfaceMotion(Player player, Vec3 localPoint, Vec3 localNormal) {
        return inner.surfaceMotion(player, localPoint, localNormal);
    }

    /** Номер штуки: корабль каждая сторона находит сама. / The contraption's id: each side finds the ship by itself. */
    @Override
    public NetKey netKey() {
        return inner.netKey();
    }

    /** На корабле с изменённым масштабом размер нашей коробки был бы неверным. / On a scaled ship the size of our box would be wrong. */
    @Override
    public boolean alignsHitbox() {
        return inner.alignsHitbox() && ship.alignsHitbox();
    }

    /**
     * Без /climb игрока со штукой на корабле сталкивают сами Create и Sable - туда не вмешиваемся.
     * Without /climb Create and Sable themselves collide the player with a contraption on a ship - we do not interfere.
     */
    @Override
    public boolean collidesNatively() {
        return true;
    }

    /**
     * Sable знает только корабль, а вращения штуки не знает: игрока ставим сами, в его точку на штуке.
     * Sable knows only the ship and does not know the contraption's spinning: we put the player at his point on it ourselves.
     */
    @Override
    public boolean carriesNatively(Player player) {
        return false;
    }

    /** См. carriesNatively. / See carriesNatively. */
    @Override
    public boolean movesPlayerItself(Player player) {
        return false;
    }

    /** Привязать к кораблю (сервер) - как на его борту. / Bind to the ship (server) - as on its side. */
    @Override
    public void holdPlayer(Player player) {
        ship.holdPlayer(player);
    }

    /** Отвязать от корабля: иначе Sable вёз бы игрока вторым. / Unbind from the ship: otherwise Sable would carry the player too. */
    @Override
    public void releasePlayer(Player player) {
        ship.releasePlayer(player);
    }

    /** Строка для F3. / A line for F3. */
    @Override
    public String debugNative(Player player) {
        String own = inner.debugNative(player);
        return (own == null ? "contraption" : own) + " on a ship | " + ship.debugNative(player);
    }
}
