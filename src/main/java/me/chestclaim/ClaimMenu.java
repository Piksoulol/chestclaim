package me.chestclaim;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;

import java.util.*;

/** A vanilla 3-row chest screen used as buttons, so clients need no mod. */
public class ClaimMenu extends ChestMenu {
    private static final int LEFT = 11, MIDDLE = 13, RIGHT = 15;

    private final SimpleContainer buttons;
    private final Level level;
    private final BlockPos pos;
    private final boolean opPrompt;

    private ClaimMenu(int id, Inventory inv, SimpleContainer buttons, Level level, BlockPos pos, boolean opPrompt) {
        super(MenuType.GENERIC_9x3, id, inv, buttons, 3);
        this.buttons = buttons;
        this.level = level;
        this.pos = pos;
        this.opPrompt = opPrompt;
    }

    static void open(ServerPlayer player, BlockPos pos, boolean opPrompt) {
        Level level = player.level();
        BlockPos at = pos.immutable();
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> {
            ClaimMenu menu = new ClaimMenu(id, inv, new SimpleContainer(27), level, at, opPrompt);
            menu.draw();
            return menu;
        }, Component.literal(opPrompt ? "Unclaim this chest?" : "Chest Claim")));
    }

    private void draw() {
        buttons.clearContent();
        Claims.Claim claim = Claims.get(level, pos);
        if (opPrompt) {
            if (claim == null) return;
            button(LEFT, Items.LIME_WOOL, "Yes, unclaim it", List.of());
            button(MIDDLE, Items.PAPER, "Claimed by " + claim.ownerName, List.of("Do you want to unclaim it?"));
            button(RIGHT, Items.RED_WOOL, "No, keep it", List.of());
        } else if (claim == null) {
            button(MIDDLE, Items.LIME_WOOL, "Claim this chest", List.of());
        } else {
            List<String> lore = new ArrayList<>(List.of(
                    "1. Write names in a Book and Quill,",
                    "   one per line, then press Done",
                    "2. Pick the book up with your mouse",
                    "3. Click this book with it",
                    "The book's names replace the list",
                    "Allowed now:"));
            if (claim.allowed.isEmpty()) lore.add("- nobody else");
            claim.allowed.forEach(n -> lore.add("- " + n));
            button(MIDDLE, Items.WRITABLE_BOOK, "Allowed players", lore);
            button(RIGHT, Items.BARRIER, "Unclaim", List.of());
        }
    }

    private void button(int slot, Item item, String name, List<String> lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        stack.set(DataComponents.LORE, new ItemLore(lore.stream()
                .limit(64).<Component>map(Component::literal).toList()));
        buttons.setItem(slot, stack);
    }

    @Override
    public void clicked(int slot, int mouse, ClickType type, Player player) {
        // Normal clicks in the player's own inventory let them pick up their book.
        if (type == ClickType.PICKUP && (slot >= 27 || slot == -999)) {
            super.clicked(slot, mouse, type, player);
            return;
        }
        if (type == ClickType.PICKUP && slot >= 0 && player instanceof ServerPlayer sp) press(slot, sp);
        sendAllDataToRemote(); // undo anything the client moved on its own
    }

    private void press(int slot, ServerPlayer player) {
        if (!stillValid(player)) return;
        Claims.Claim claim = Claims.get(level, pos); // re-check: it may have changed

        if (opPrompt) {
            if (!ChestClaimMod.isOp(player)) return;
            if (slot == LEFT && claim != null) {
                Claims.unclaim(level, pos);
                ChestClaimMod.message(player, "Chest unclaimed.");
                player.closeContainer();
            } else if (slot == RIGHT) {
                player.closeContainer();
            }
            return;
        }

        if (claim == null) {
            if (slot == MIDDLE) {
                Claims.put(level, pos, new Claims.Claim(player.getUUID(), player.getScoreboardName()));
                ChestClaimMod.message(player, "Chest claimed.");
                draw();
            }
            return;
        }
        if (!claim.owner.equals(player.getUUID())) return;

        if (slot == RIGHT) {
            Claims.unclaim(level, pos);
            ChestClaimMod.message(player, "Chest unclaimed.");
            player.closeContainer();
        } else if (slot == MIDDLE) {
            readBook(player, claim);
        }
    }

    private void readBook(ServerPlayer player, Claims.Claim claim) {
        WritableBookContent book = getCarried().get(DataComponents.WRITABLE_BOOK_CONTENT);
        if (book == null) {
            ChestClaimMod.message(player, "Hold a Book and Quill on your cursor, then click.");
            return;
        }
        Set<String> names = new LinkedHashSet<>();
        book.getPages(false)
                .flatMap(page -> Arrays.stream(page.split("[\\s,]+")))
                .filter(n -> n.matches("\\.?[A-Za-z0-9_]{1,16}")) // leading dot: Bedrock players
                .forEach(n -> names.add(n.toLowerCase(Locale.ROOT)));
        claim.allowed = names;
        Claims.put(level, pos, claim);
        ChestClaimMod.message(player, "Saved " + names.size() + " allowed player(s).");
        draw();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level() == level
                && player.blockPosition().distSqr(pos) <= 64
                && level.getBlockState(pos).getBlock() instanceof ChestBlock;
    }
}
