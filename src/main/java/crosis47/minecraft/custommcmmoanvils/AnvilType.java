package crosis47.minecraft.custommcmmoanvils;

import com.gmail.nossr50.datatypes.skills.PrimarySkillType;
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
        item.editMeta(meta -> {
            meta.itemName(Component.text(name));
            meta.setItemModel(itemKey);
            meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        });
        return item;
    }

    ShapedRecipe recipe() {
        var recipe = new ShapedRecipe(itemKey, newItem());
        recipe.shape("III", " B ", "BBB");
        recipe.setIngredient('I', ingot);
        recipe.setIngredient('B', block);
        return recipe;
    }
}
