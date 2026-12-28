package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.GravityClimb;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * 25.12: часть мода только для клиента: экран настроек в списке модов.
 * Client-only part of the mod: the settings screen in the mod list.
 */
@Mod(value = GravityClimb.MODID, dist = Dist.CLIENT)
public class GravityClimbClient {
    public GravityClimbClient(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }
}
