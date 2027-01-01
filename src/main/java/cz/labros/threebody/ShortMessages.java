package cz.labros.threebody;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Hints above the hotbar that stay twice as long as vanilla ones (6 s instead
 * of 3 s). The client fixes how long one lasts, so it is sent again before it
 * starts to fade. A newer hint replaces an older one.
 */
final class ShortMessages {
    private static final int RESEND_AFTER_TICKS = 30;
    private static final int RESENDS = 2;
    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private ShortMessages() {
    }

    static void send(ServerPlayerEntity player, Text message) {
        player.sendMessage(message, true);
        PENDING.put(player.getUuid(), new Pending(message));
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> PENDING.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Iterator<Map.Entry<UUID, Pending>> iterator = PENDING.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<UUID, Pending> entry = iterator.next();
                Pending pending = entry.getValue();
                if (++pending.ticks < RESEND_AFTER_TICKS) {
                    continue;
                }
                ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
                if (player == null) {
                    iterator.remove();
                    continue;
                }
                player.sendMessage(pending.message, true);
                pending.ticks = 0;
                if (++pending.resent >= RESENDS) {
                    iterator.remove();
                }
            }
        });
    }

    private static final class Pending {
        private final Text message;
        private int ticks;
        private int resent;

        private Pending(Text message) {
            this.message = message;
        }
    }
}
