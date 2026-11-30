package crosis47.minecraft.custommcmmoanvils;

import org.bukkit.Bukkit;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;

enum BedrockStationModel {
    REPAIR_SOUTH(AnvilType.REPAIR, BlockFace.SOUTH, 1, 0),
    REPAIR_WEST(AnvilType.REPAIR, BlockFace.WEST, 2, 90),
    REPAIR_NORTH(AnvilType.REPAIR, BlockFace.NORTH, 3, 180),
    REPAIR_EAST(AnvilType.REPAIR, BlockFace.EAST, 4, 270),
    SALVAGE_SOUTH(AnvilType.SALVAGE, BlockFace.SOUTH, 5, 0),
    SALVAGE_WEST(AnvilType.SALVAGE, BlockFace.WEST, 6, 90),
    SALVAGE_NORTH(AnvilType.SALVAGE, BlockFace.NORTH, 7, 180),
    SALVAGE_EAST(AnvilType.SALVAGE, BlockFace.EAST, 8, 270);

    private final AnvilType type;
    private final BlockFace facing;
    private final int power;
    private final int rotation;

    BedrockStationModel(AnvilType type, BlockFace facing, int power, int rotation) {
        this.type = type;
        this.facing = facing;
        this.power = power;
        this.rotation = rotation;
    }

    static BedrockStationModel of(AnvilType type, BlockData anvil) {
        var facing = ((Directional) anvil).getFacing();
        for (var model : values()) {
            if (model.type == type && model.facing == facing) {
                return model;
            }
        }
        throw new IllegalArgumentException("Unexpected anvil facing " + facing);
    }

    AnvilType type() {
        return type;
    }

    int rotation() {
        return rotation;
    }

    String identifier() {
        // Vanilla sculk sensors always have zero power while inactive.
        return "minecraft:sculk_sensor[power=" + power + ",sculk_sensor_phase=inactive,waterlogged=false]";
    }

    BlockData blockData() {
        return Bukkit.createBlockData(identifier());
    }
}
