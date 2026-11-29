package crosis47.minecraft.custommcmmoanvils;

import com.gmail.nossr50.config.WorldBlacklist;
import com.gmail.nossr50.datatypes.player.McMMOPlayer;
import com.gmail.nossr50.datatypes.skills.PrimarySkillType;
import com.gmail.nossr50.datatypes.skills.SubSkillType;
import com.gmail.nossr50.locale.LocaleLoader;
import com.gmail.nossr50.mcMMO;
import com.gmail.nossr50.util.player.UserManager;
import com.gmail.nossr50.util.skills.RankUtils;
import com.gmail.nossr50.util.skills.SkillUtils;
import com.gmail.nossr50.util.text.StringUtils;
import com.gmail.nossr50.worldguard.WorldGuardManager;
import com.gmail.nossr50.worldguard.WorldGuardUtils;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Adapter for the mcMMO 2.3.002 anvil listener and skill managers. */
final class AnvilIntegration {
    private final mcMMO mcmmo;

    AnvilIntegration(mcMMO mcmmo) {
        this.mcmmo = mcmmo;
    }

    void interact(AnvilType type, PlayerInteractEvent event) {
        var action = event.getAction();
        var player = event.getPlayer();
        if (action == Action.RIGHT_CLICK_BLOCK) {
            event.setCancelled(true);
        }
        if (event.getHand() != EquipmentSlot.HAND || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR || !mayUse(player, type.skill())) {
            return;
        }
        if (mcmmo.getGeneralConfig().getAbilitiesOnlyActivateWhenSneaking() && !player.isSneaking()) {
            return;
        }

        var profile = UserManager.getPlayer(player);
        if (profile == null) {
            return;
        }
        var heldItem = player.getInventory().getItemInMainHand();
        if (type == AnvilType.REPAIR) {
            repair(profile, heldItem, action);
        } else {
            salvage(profile, heldItem, event);
        }
    }

    private void repair(McMMOPlayer profile, ItemStack heldItem, Action action) {
        if (!mcMMO.getRepairableManager().isRepairable(heldItem)) {
            return;
        }
        var repair = profile.getRepairManager();
        if (action == Action.LEFT_CLICK_BLOCK) {
            if (repair.checkConfirmation(false)) {
                repair.setLastAnvilUse(0);
                profile.getPlayer().sendMessage(LocaleLoader.getString("Skills.Cancelled",
                        LocaleLoader.getString("Repair.Pretty.Name")));
            }
        } else if (action == Action.RIGHT_CLICK_BLOCK && heldItem.getAmount() == 1
                && repair.checkConfirmation(heldItem, true)) {
            repair.handleRepair(heldItem);
        }
    }

    private void salvage(McMMOPlayer profile, ItemStack heldItem, PlayerInteractEvent event) {
        var salvageable = mcMMO.getSalvageableManager().getSalvageable(heldItem.getType());
        if (salvageable == null) {
            return;
        }
        var player = profile.getPlayer();
        var salvage = profile.getSalvageManager();
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            if (salvage.checkConfirmation(false)) {
                salvage.setLastAnvilUse(0);
                player.sendMessage(LocaleLoader.getString("Skills.Cancelled",
                        LocaleLoader.getString("Salvage.Pretty.Name")));
            }
            return;
        }
        if (heldItem.getAmount() != 1) {
            return;
        }
        var scrapCollector = SubSkillType.SALVAGE_SCRAP_COLLECTOR;
        if (!RankUtils.hasUnlockedSubskill(player, scrapCollector)) {
            var unlock = String.valueOf(RankUtils.getUnlockLevel(scrapCollector));
            int minimumLevel = salvageable.getMinimumLevel();
            if (profile.getSkillLevel(PrimarySkillType.SALVAGE) < minimumLevel) {
                player.sendMessage(LocaleLoader.getString("Salvage.Skills.ScrapCollector.LockedAndItem", unlock,
                        String.valueOf(minimumLevel), StringUtils.getPrettyMaterialString(heldItem.getType())));
            } else {
                player.sendMessage(LocaleLoader.getString("Salvage.Skills.ScrapCollector.Locked", unlock));
            }
        } else if (salvage.checkConfirmation(heldItem, true)) {
            SkillUtils.removeAbilityBoostsFromInventory(player);
            salvage.handleSalvage(event.getClickedBlock().getLocation(), heldItem);
        }
    }

    void placed(AnvilType type, Player player) {
        var profile = UserManager.getPlayer(player);
        if (profile == null || !mayUse(player, type.skill())) {
            return;
        }
        if (type == AnvilType.REPAIR) {
            profile.getRepairManager().placedAnvilCheck();
        } else {
            profile.getSalvageManager().placedAnvilCheck();
        }
    }

    private boolean mayUse(Player player, PrimarySkillType skill) {
        return !WorldBlacklist.isWorldBlacklisted(player.getWorld())
                && (!WorldGuardUtils.isWorldGuardLoaded() || WorldGuardManager.getInstance().hasMainFlag(player))
                && mcmmo.getSkillTools().doesPlayerHaveSkillPermission(player, skill);
    }
}
