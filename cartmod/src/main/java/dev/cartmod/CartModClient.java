package dev.cartmod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class CartModClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("cartmod", "main"));
        KeyMapping insta = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.cartmod.insta", InputConstants.KEY_C, category));
        KeyMapping xbow = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.cartmod.xbow", InputConstants.KEY_V, category));

        CartRunner runner = new CartRunner();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            boolean doInsta = false;
            boolean doXbow = false;
            while (insta.consumeClick()) doInsta = true;
            while (xbow.consumeClick()) doXbow = true;

            if (runner.busy()) {
                runner.tick(mc);
            } else if (doInsta) {
                runner.startInsta(mc);
            } else if (doXbow) {
                runner.startXbow(mc);
            }
        });
    }
}
