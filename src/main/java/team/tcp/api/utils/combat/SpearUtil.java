// F:/TCPHack/src/main/java/team/tcp/api/utils/combat/SpearUtil.java
/*
 * 长矛识别（跨版本）。
 *
 * 背景：业主服务器是多版本互通，长矛在 1.21.11「Mounts of Mayhem」才进原版，
 * 1.21.1 客户端里根本没有长矛这个物品——服务端把长矛下发给客户端时，
 * 客户端看到的就是一把「下界合金剑」，注册表 ID、物品类、标签全都和合金剑一样。
 * 所以只按 ID/名字判断永远识别不出来，必须叠多路信号：
 *
 *   1. 物品 ID path 含关键词（真长矛、或服务端注册了 custom:spear 之类）
 *   2. 物品类简单名含 Spear（1.21.11 的 SpearItem，装高版本时直接命中）
 *   3. 显示名 / 自定义名含关键词（服务端把名字改成「长矛」「XXX之矛」）
 *   4. 附魔 ID 含长矛专属关键词（业主打听到的判据：有些附魔只能附到长矛上）
 *   5. 属性修饰符里带「攻击距离 / 交互距离」加成——原版剑没有这个加成，
 *      只有长矛这种长柄武器才会有，是跨版本移植时最难抹掉的痕迹
 *
 * 全部命中都靠日志可查：reason() 返回命中的那一路，模块 Debug 打开就能看到。
 */
package team.tcp.api.utils.combat;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.util.Locale;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;

/**
 * 跨版本长矛识别。纯静态工具，无状态、无缓存（每次调用只有几次注册表查表，开销可忽略），
 * 因此物品被服务端改 NBT / 换附魔后立刻生效，不会读到过期结果。
 */
public final class SpearUtil {
    /** 默认关键词：英文类 + 中文类，用户可在模块里追加。 */
    public static final String DEFAULT_TOKENS = "spear,lance,pike,glaive,halberd,长矛,枪矛";
    /** 只可能出现在长矛上的附魔关键词（含 1.21.11 的 lunge 与常见服务端自定义名）。 */
    private static final String[] ENCHANT_TOKENS = {
        "spear", "lance", "lunge", "thrust", "impale", "pierce", "skewer", "charge"
    };
    /** 攻击/交互距离类属性的 ID 关键词。 */
    private static final String[] RANGE_ATTR_TOKENS = {
        "interaction_range", "attack_range", "reach"
    };
    /** 允许参与「距离加成」判定的武器类物品 path 关键词。 */
    private static final String[] WEAPON_TOKENS = {
        "sword", "axe", "trident", "mace", "spear"
    };

    private SpearUtil() {
    }

    /** 默认关键词判断。 */
    public static boolean isSpear(ItemStack stack) {
        return reason(stack, DEFAULT_TOKENS) != null;
    }

    /** 追加自定义关键词判断（逗号 / 竖线 / 空格分隔）。 */
    public static boolean isSpear(ItemStack stack, String extraTokens) {
        return reason(stack, extraTokens) != null;
    }

    /** 主手是否持长矛。 */
    public static boolean isHoldingSpear(PlayerEntity player) {
        return player != null && isSpear(player.getMainHandStack(), DEFAULT_TOKENS);
    }

    /** 主手或副手是否持长矛。 */
    public static boolean isHoldingSpearAnyHand(PlayerEntity player) {
        if (player == null) {
            return false;
        }
        return isSpear(player.getMainHandStack(), DEFAULT_TOKENS)
            || isSpear(player.getOffHandStack(), DEFAULT_TOKENS);
    }

    /**
     * 返回命中的那一路信号（用于 Debug 输出），不是长矛返回 {@code null}。
     * 顺序按「越确定越靠前」排列：ID &gt; 类名 &gt; 名字 &gt; 附魔 &gt; 距离属性。
     */
    public static String reason(ItemStack stack, String extraTokens) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String tokens = extraTokens == null || extraTokens.isBlank()
            ? DEFAULT_TOKENS
            : DEFAULT_TOKENS + "," + extraTokens;

        String id = Registries.ITEM.getId(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
        if (containsToken(id, tokens)) {
            return "id:" + id;
        }

        String cls = stack.getItem().getClass().getSimpleName().toLowerCase(Locale.ROOT);
        if (cls.contains("spear")) {
            return "class:" + cls;
        }

        String name = stack.getName().getString().toLowerCase(Locale.ROOT);
        if (containsToken(name, tokens)) {
            return "name:" + name;
        }

        String enchant = spearEnchantment(stack);
        if (enchant != null) {
            return "enchant:" + enchant;
        }

        if (isWeaponLike(stack) && hasRangeBonus(stack)) {
            return "range-attr";
        }
        return null;
    }

    /** 找长矛专属附魔，返回附魔 ID；没有返回 null。 */
    public static String spearEnchantment(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasEnchantments()) {
            return null;
        }
        for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry
            : EnchantmentHelper.getEnchantments(stack).getEnchantmentEntries()) {
            String id = entryId(entry.getKey());
            if (id.isEmpty()) {
                continue;
            }
            for (String token : ENCHANT_TOKENS) {
                if (id.contains(token)) {
                    return id;
                }
            }
        }
        return null;
    }

    /** 是否带攻击 / 交互距离加成（原版剑没有，长矛才有）。 */
    public static boolean hasRangeBonus(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        AttributeModifiersComponent modifiers =
            (AttributeModifiersComponent) stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (modifiers == null) {
            return false;
        }
        boolean[] found = {false};
        modifiers.applyModifiers(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (found[0]) {
                return;
            }
            String id = entryId(attribute);
            if (id.isEmpty()) {
                return;
            }
            for (String token : RANGE_ATTR_TOKENS) {
                if (id.contains(token)) {
                    found[0] = true;
                    return;
                }
            }
        });
        return found[0];
    }

    /** 粗略的「武器类」判断，用来给距离加成信号设门槛，避免把工具误判成长矛。 */
    public static boolean isWeaponLike(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        String id = Registries.ITEM.getId(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
        for (String token : WEAPON_TOKENS) {
            if (id.contains(token)) {
                return true;
            }
        }
        String cls = stack.getItem().getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return cls.contains("sword") || cls.contains("axe") || cls.contains("trident")
            || cls.contains("mace") || cls.contains("spear");
    }

    /** 注册表条目转小写 ID 字符串，取不到返回空串。 */
    private static <T> String entryId(RegistryEntry<T> entry) {
        if (entry == null) {
            return "";
        }
        final RegistryKey<T> key = entry.getKey().orElse(null);
        if (key == null || key.getValue() == null) {
            return "";
        }
        return key.getValue().toString().toLowerCase(Locale.ROOT);
    }

    /** 逗号 / 中文逗号 / 竖线 / 分号 / 空白分隔的关键词表里，text 是否命中任意一个。 */
    private static boolean containsToken(String text, String tokens) {
        if (text == null || text.isEmpty() || tokens == null || tokens.isEmpty()) {
            return false;
        }
        for (String raw : tokens.split("[,，|;；\\s]+")) {
            String token = raw.trim().toLowerCase(Locale.ROOT);
            if (!token.isEmpty() && text.contains(token)) {
                return true;
            }
        }
        return false;
    }
}
