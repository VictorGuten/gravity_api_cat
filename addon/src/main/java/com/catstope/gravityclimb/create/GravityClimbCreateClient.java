package com.catstope.gravityclimb.create;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * 29.12: часть аддона только для клиента: экран настроек в списке модов.
 * Client-only part of the addon: the settings screen in the mod list.
 */
@Mod(value = GravityClimbCreate.MODID, dist = Dist.CLIENT)
public class GravityClimbCreateClient {
    public GravityClimbCreateClient(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }
}
