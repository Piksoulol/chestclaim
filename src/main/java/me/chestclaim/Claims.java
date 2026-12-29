package me.chestclaim;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

/** Claims are saved to <world>/chestclaim.json. */
public final class Claims {
    public static final class Claim {
        public UUID owner;
        public String ownerName;
        public Set<String> allowed = new LinkedHashSet<>(); // lower-case names

        Claim(UUID owner, String ownerName) {
            this.owner = owner;
            this.ownerName = ownerName;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Map<String, Claim> claims = new HashMap<>();
    private static Path file;

    static void load(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve("chestclaim.json");
        claims = new HashMap<>();
        if (!Files.exists(file)) return;
        try {
            Map<String, Claim> read = GSON.fromJson(Files.readString(file),
                    new TypeToken<HashMap<String, Claim>>() {}.getType());
            if (read != null) claims = read;
        } catch (Exception e) {
            // Refuse to start, so a damaged file is never overwritten with nothing.
            throw new IllegalStateException("Could not read " + file, e);
        }
    }

    static void save() {
        try {
            Path tmp = file.resolveSibling("chestclaim.json.tmp");
            Files.writeString(tmp, GSON.toJson(claims));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[chestclaim] Save failed: " + e);
        }
    }

    private static String key(Level level, BlockPos pos) {
        return level.dimension() + "|" + pos.asLong();
    }

    /** The chest itself, plus the other half if it is a double chest. */
    private static List<BlockPos> halves(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ChestBlock)) return List.of();
        if (state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return List.of(pos);
        return List.of(pos, pos.relative(ChestBlock.getConnectedDirection(state)));
    }

    static Claim get(Level level, BlockPos pos) {
        for (BlockPos p : halves(level, pos)) {
            Claim c = claims.get(key(level, p));
            if (c != null) return c;
        }
        return null;
    }

    /** Stores the claim on both halves (also used after a change). */
    static void put(Level level, BlockPos pos, Claim claim) {
        for (BlockPos p : halves(level, pos)) claims.put(key(level, p), claim);
        save();
    }

    static void unclaim(Level level, BlockPos pos) {
        for (BlockPos p : halves(level, pos)) claims.remove(key(level, p));
        save();
    }

    static void removeBroken(Level level, BlockPos pos) {
        if (claims.remove(key(level, pos)) != null) save();
    }
}
