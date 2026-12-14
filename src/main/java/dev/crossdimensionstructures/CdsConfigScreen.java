package dev.crossdimensionstructures;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value="crossdimensionstructures",dist=Dist.CLIENT)
public final class CdsConfigScreen {
    public CdsConfigScreen(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,ConfigurationScreen::new);
    }
}
