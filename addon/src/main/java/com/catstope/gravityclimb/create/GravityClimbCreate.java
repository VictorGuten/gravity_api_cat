package com.catstope.gravityclimb.create;

import com.catstope.gravityclimb.create.contraption.CreateSurfaces;
import com.catstope.gravityclimb.create.sable.SableSurfaces;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Главный класс аддона «Gravity Climb: Create & Aeronautics». Нужен ядру Gravity Climb API (без него NeoForge
 * не запустит игру и скажет, какой мод нужен). Create и Create Aeronautics (Sable) необязательны: модули
 * совместимости включаются, только если нужный мод установлен, - их классы до этого даже не грузятся.
 * Модули регистрируют свои движущиеся поверхности в ядре (MovingSurfaces.register).
 */
@Mod(GravityClimbCreate.MODID)
public class GravityClimbCreate {
    public static final String MODID = "gravity_climb_create";
    public static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Конструктор аддона. Подписывается на этап «общая настройка» и подключает файл настроек.
     */
    public GravityClimbCreate(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(GravityClimbCreate::onCommonSetup);
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER, AddonSettings.SERVER_SPEC); // 29.12
    }

    /**
     * 20.12: совместимость включаем на этапе «общая настройка» (FMLCommonSetupEvent), когда все моды уже загружены
     * и зарегистрировали свои блоки, - а не в конструкторе, параллельно с загрузкой Create. Работа ставится
     * в очередь главного потока (enqueueWork), чтобы не пересекаться с другими модами.
     * (Вылет при запуске 17.12 и 20.12: Registrate у Create не смог зарегистрировать блоки - «unused register callbacks».)
     */
    private static void onCommonSetup(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            if (ModList.get().isLoaded("create")) {
                CreateSurfaces.init();
                com.catstope.gravityclimb.create.belt.BeltSurfaceMotion.init();
                // 20.12 (шаг 2): наклонные ленты - ровная плита для нашей физики
                com.catstope.gravityclimb.create.belt.BeltSlopeSurfaces.init();
                LOGGER.info("Gravity Climb: Create found, climbing on contraptions enabled");
            }
            if (ModList.get().isLoaded("sable")) {
                SableSurfaces.init();
                if (ModList.get().isLoaded("create")) {
                    // 26.12: штуки Create, которые стоят на кораблях / Create contraptions standing on ships
                    CreateSurfaces.setShipFinder(SableSurfaces::shipOf);
                    // 26.12: ленты Create на палубе и бортах кораблей / Create belts on the decks and sides of ships
                    SableSurfaces.setBeltCheck(com.catstope.gravityclimb.create.belt.BeltSurfaceMotion::isFlatBelt);
                    // 26.12: наклонные ленты на кораблях - та же ровная плита / sloped belts on ships - the same flat slab
                    SableSurfaces.setSlabs(com.catstope.gravityclimb.create.belt.BeltSlopeSurfaces::slabsIn,
                            com.catstope.gravityclimb.create.belt.BeltSlopeSurfaces::slabOf);
                    com.catstope.gravityclimb.create.belt.BeltSlopeSurfaces.setShipFinder(SableSurfaces::shipAt);
                }
                LOGGER.info("Gravity Climb: Sable found, climbing on ships enabled");
            }
        });
    }
}
