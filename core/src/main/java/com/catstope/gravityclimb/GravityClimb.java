package com.catstope.gravityclimb;

import com.catstope.gravityclimb.network.ClimbNetwork;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

/**
 * Главный класс ядра (Gravity Climb API). NeoForge создаёт его при загрузке.
 * Регистрирует сетевые пакеты; остальное (события, команда) подключается через @EventBusSubscriber.
 *
 * Совместимость с Create и Create Aeronautics живёт в отдельном аддоне (gravity_climb_create): он сам регистрирует
 * свои движущиеся поверхности в ядре через {@link com.catstope.gravityclimb.climb.MovingSurfaces#register}.
 * Ядро про Create и Sable ничего не знает.
 *
 * Main class of the core (Gravity Climb API). NeoForge creates it on loading. It registers the network packets and the
 * settings; the rest (events, commands) is connected through @EventBusSubscriber.
 *
 * Support for Create and Create Aeronautics lives in a separate addon (gravity_climb_create): it registers its moving
 * surfaces in the core through {@link com.catstope.gravityclimb.climb.MovingSurfaces#register}. The core itself knows
 * nothing about Create and Sable.
 */
@Mod(GravityClimb.MODID)
public class GravityClimb {
    public static final String MODID = "gravity_climb_api";
    public static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Конструктор мода: подписывает регистрацию сетевых пакетов на шину событий мода.
     * Mod constructor: subscribes the packet registration to the mod event bus and connects both settings files.
     */
    public GravityClimb(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(ClimbNetwork::register);
        modContainer.registerConfig(ModConfig.Type.CLIENT, Settings.CLIENT_SPEC);
        modContainer.registerConfig(ModConfig.Type.SERVER, Settings.SERVER_SPEC);
        LOGGER.info("Gravity Climb API loaded: use /climb to toggle wall walking");
    }
}
