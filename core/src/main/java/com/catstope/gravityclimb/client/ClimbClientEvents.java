package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.GravityClimb;
import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.minecraft.client.Minecraft;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Отрисовка: поворачивает модель игрока на поверхность, по которой он идёт.
 * Drawing: turns the player model to the surface he walks on.
 */
@EventBusSubscriber(modid = GravityClimb.MODID, value = Dist.CLIENT)
public final class ClimbClientEvents {
    private ClimbClientEvents() {}

    /**
     * Конец тика клиентского мира: перенести своего игрока вместе с движущейся структурой.
     * Именно здесь, а не в тике игрока: за тик клиент сначала обновляет сущности (игрок делает шаг),
     * потом блоки (подшипник Create поворачивает штуку), и только потом наступает этот момент.
     * Перенос сразу после поворота держит игрока и штуку в одном и том же тике - иначе игрок
     * рисовался на тик позади штуки и «отставал» от неё. Следующий шаг игрока считается уже от новой позы.
     *
     * End of the client world tick: carry the local player along with a moving structure. Exactly here and not in the
     * player's tick: during a tick the client first updates entities (the player makes his step), then blocks (a Create
     * bearing turns the contraption), and only then comes this moment. Carrying right after the turn keeps the player and
     * the contraption in the same tick - otherwise the player was drawn a tick behind the contraption and "lagged". The
     * player's next step is already computed from the new pose.
     */
    @SubscribeEvent
    public static void onLevelTickPost(LevelTickEvent.Post event) {
        if (!event.getLevel().isClientSide) {
            return;
        }
        Player p = Minecraft.getInstance().player;
        if (p != null && p.level() == event.getLevel()) {
            ClimbLogic.carryWithSurface(p, ClimbLogic.state(p));
        }
        // другие игроки, висящие на движущейся постройке: ставим их на нашу копию этой постройки
        // other players hanging on a moving structure: put them on our copy of it
        for (Player other : event.getLevel().players()) {
            if (other != p) {
                ClimbLogic.anchorRemote(other, ClimbLogic.state(other));
            }
        }
    }

    /**
     * Перед отрисовкой модели: снять мировое растяжение Pehkui, перейти к центру кубика у ног,
     * повернуть рамкой, вернуть ноги на поверхность (на наклонной - чуть ниже, см. surfaceDrop), растянуть заново по осям модели.
     * Приоритет LOWEST: если другой мод отменил отрисовку, мы ничего не добавляем в стек.
     * Before drawing the model: undo Pehkui's stretching along world axes, go to the centre of the foot cube, turn by the
     * frame, put the feet back on the surface (slightly lower on a tilted one, see surfaceDrop), stretch again along the
     * model's axes. Priority LOWEST: if another mod cancelled the drawing, we add nothing to the stack.
     */
    // LOWEST и без отменённых событий: если другой мод отменил отрисовку, мы ничего не добавляем в стек
    // LOWEST + not receiving cancelled events: if another mod cancels the render, we never push.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPre(RenderLivingEvent.Pre<?, ?> event) {
        if (!(event.getEntity() instanceof Player) && !GuiEntityRender.active()
                && com.catstope.gravityclimb.zone.VehicleGravity.turns(event.getEntity())) { // 25.12: моб на своём «полу» / a mob on its own "floor"
            event.getPoseStack().pushPose();
            VehicleTurn.apply(event.getEntity(), event.getPartialTick(), event.getPoseStack());
            return;
        }
        if (!(event.getEntity() instanceof Player p) || GuiEntityRender.active()) {
            return;
        }
        Quaternionf frame = ClimbLogic.modelFrame(p, event.getPartialTick());
        if (frame == null) {
            return;
        }
        ClimbState s = ClimbLogic.state(p);
        PoseStack pose = event.getPoseStack();
        float half = p.getBbWidth() * 0.5F;
        // Моды размера (Pehkui) растягивают модель по осям МИРА ещё до нас. Снимаем это растяжение, поворачиваем модель и
        // растягиваем заново по её собственным осям, чтобы «высота» и на стене шла вдоль тела.
        // Scaling mods (Pehkui) stretch the model along WORLD axes before we get here. Undo that, turn the
        // model, then stretch it again along the model's own axes, so "height" stays along the body on walls.
        Vector3f scale = pose.last().pose().getScale(new Vector3f());
        boolean scaled = Math.abs(scale.x - 1.0F) > 1.0E-4F || Math.abs(scale.y - 1.0F) > 1.0E-4F || Math.abs(scale.z - 1.0F) > 1.0E-4F;
        pose.pushPose();
        if (scaled) {
            pose.scale(1.0F / scale.x, 1.0F / scale.y, 1.0F / scale.z);
        }
        // 19.12: на быстро вращающейся штуке ваниль ставит модель между тиками на прямую (внутрь штуки) -
        // переставляем её на дугу, в точку на штуке (ClimbLogic.anchorOnCarrier)
        // on a fast spinning contraption vanilla puts the model between ticks on a straight line (inside the contraption) -
        // move it onto the arc, to its point on the contraption (ClimbLogic.anchorOnCarrier)
        Vec3 fix = ClimbLogic.renderOffsetOnCarrier(p, event.getPartialTick());
        if (fix != null) {
            pose.translate(fix.x, fix.y, fix.z);
        }
        Vec3 turn = com.catstope.gravityclimb.climb.WallJump.turnOffset(p, frame, event.getPartialTick()); // 23.12: переворот в полёте / a flip in flight
        pose.translate(turn.x, turn.y, turn.z);
        // к центру кубика у ног (вокруг этой точки поворачивается хитбокс), повернуть к поверхности, вернуть ноги вниз
        // to the foot cube centre (the point the hitbox turns around), turn onto the surface, feet down again
        pose.translate(s.boxAxis.getStepX() * half, s.boxAxis.getStepY() * half, s.boxAxis.getStepZ() * half);
        pose.mulPose(frame);
        // on a tilted surface the axis-aligned hitbox touches it with a corner: lower the feet onto the surface
        // (на постройке с повёрнутым хитбоксом кубик у ног ровный относительно неё - там опускать не нужно)
        float drop = ClimbLogic.surfaceDropFor(p, frame.transform(new Vector3f(0.0F, 1.0F, 0.0F)), half, event.getPartialTick());
        pose.translate(0.0F, -half - drop, 0.0F);
        if (scaled) {
            pose.scale(scale.x, scale.y, scale.z);
        }
        s.renderPushed = true;
        s.renderFrameCache.set(frame);
    }

    /**
     * После отрисовки: убрать наш поворот из стека матриц.
     * After drawing: remove our turn from the matrix stack.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPost(RenderLivingEvent.Post<?, ?> event) {
        if (!(event.getEntity() instanceof Player p)) {
            if (com.catstope.gravityclimb.zone.VehicleGravity.turns(event.getEntity()) && !GuiEntityRender.active()) {
                event.getPoseStack().popPose();
            }
            return;
        }
        ClimbState s = ClimbLogic.state(p);
        if (s.renderPushed) {
            event.getPoseStack().popPose();
            s.renderPushed = false;
        }
    }
}
