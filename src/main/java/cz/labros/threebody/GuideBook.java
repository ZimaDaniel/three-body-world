package cz.labros.threebody;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.WrittenBookContentComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * A written book that explains the three suns and the eras. Every player gets
 * it once; the pages are translated by the client.
 */
final class GuideBook {
    private static final String TAG = "tbw_guide_given";
    private static final int PAGES = 13;

    private GuideBook() {
    }

    static void giveOnce(ServerPlayerEntity player) {
        if (player.addCommandTag(TAG)) {
            give(player);
        }
    }

    /** Keeps the mark across death, so that no second book is handed out. */
    static void keepMark(ServerPlayerEntity oldPlayer, ServerPlayerEntity newPlayer) {
        if (oldPlayer.getCommandTags().contains(TAG)) {
            newPlayer.addCommandTag(TAG);
        }
    }

    static void give(ServerPlayerEntity player) {
        List<RawFilteredPair<Text>> pages = new ArrayList<>(PAGES);
        for (int page = 1; page <= PAGES; page++) {
            pages.add(RawFilteredPair.of(
                    Text.translatable("book.threebodyworld.guide.page" + page)));
        }
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponentTypes.WRITTEN_BOOK_CONTENT, new WrittenBookContentComponent(
                RawFilteredPair.of("Three Body World"), "Daniel Zima", 0, pages, true));
        book.set(DataComponentTypes.CUSTOM_NAME,
                Text.translatable("book.threebodyworld.guide.name")
                        .styled(style -> style.withItalic(false)));
        if (!player.giveItemStack(book)) {
            player.dropItem(book, false);
        }
    }
}
