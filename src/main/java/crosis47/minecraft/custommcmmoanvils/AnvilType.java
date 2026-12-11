package crosis47.minecraft.custommcmmoanvils;

import com.gmail.nossr50.datatypes.skills.PrimarySkillType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataType;

enum AnvilType {
    REPAIR("repair", "mcMMO Repair Anvil", PrimarySkillType.REPAIR, Material.IRON_INGOT, Material.IRON_BLOCK),
    SALVAGE("salvage", "mcMMO Salvage Anvil", PrimarySkillType.SALVAGE, Material.GOLD_INGOT, Material.GOLD_BLOCK);

    private final String name;
    private final PrimarySkillType skill;
    private final Material ingot;
    private final Material block;
    private final NamespacedKey itemKey;
    private final NamespacedKey displayKey;
    private final String placedPrefix;

    AnvilType(String id, String name, PrimarySkillType skill, Material ingot, Material block) {
        this.name = name;
        this.skill = skill;
        this.ingot = ingot;
        this.block = block;
        itemKey = NamespacedKey.fromString("custommcmmoanvils:" + id + "_anvil");
        displayKey = NamespacedKey.fromString("custommcmmoanvils:" + id + "_anvil_display");
        placedPrefix = "placed_" + id + "_";
    }

    String displayName() {
        return name;
    }

    PrimarySkillType skill() {
        return skill;
    }

    NamespacedKey itemKey() {
        return itemKey;
    }

    NamespacedKey displayKey() {
        return displayKey;
    }

    String placedPrefix() {
        return placedPrefix;
    }

    ItemStack newItem() {
        var item = ItemStack.of(Material.ANVIL);
        decorate(item);
        return item;
    }

    void decorate(ItemStack item) {
        if (!item.isDataOverridden(DataComponentTypes.ITEM_NAME)) {
            item.setData(DataComponentTypes.ITEM_NAME, Component.text(name));
        }
        item.setData(DataComponentTypes.ITEM_MODEL, itemKey);
        item.editPersistentDataContainer(data -> data.set(itemKey, PersistentDataType.BYTE, (byte) 1));
    }

    ShapedRecipe recipe() {
        var recipe = new ShapedRecipe(itemKey, newItem());
        recipe.shape("III", " B ", "BBB");
        recipe.setIngredient('I', ingot);
        recipe.setIngredient('B', block);
        return recipe;
    }
}
