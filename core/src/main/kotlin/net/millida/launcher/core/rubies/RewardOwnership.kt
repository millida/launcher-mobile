package net.millida.launcher.core.rubies

import net.millida.launcher.core.cosmetics.splitVariantCode

/**
 * Whether a chest's whole item reached the wardrobe (desktop `rewardOwnership.ts`).
 * Only a new item or a completed fragment set is an ownership grant.
 */
object RewardOwnership {
    private const val ITEM = "ITEM"
    private const val FRAGMENTS = "FRAGMENTS"

    fun grantedCodes(drops: List<ChestDrop>): List<String> = drops.mapNotNull { drop ->
        val granted = when (drop.kind) {
            ITEM -> !drop.duplicate
            FRAGMENTS -> drop.completed
            else -> false
        }
        val code = drop.item?.code?.takeIf { it.isNotBlank() }
        if (granted && code != null) chestItemCode(code, drop.variant?.name) else null
    }

    /**
     * The owned list names a variant only for items the catalogue splits into
     * several, while the drop names its variant: comparing codes as they are
     * sent players to support about an item that was there (desktop 13.11.2026).
     * A bare code covers its variants and a variant covers its item.
     */
    fun missing(drops: List<ChestDrop>, owned: List<String>): List<String> {
        val have = owned.toHashSet()
        val bases = owned.mapTo(HashSet()) { splitVariantCode(it).first }
        return grantedCodes(drops).filter { code ->
            if (code in have) return@filter false
            val (base, variant) = splitVariantCode(code)
            if (variant.isNotEmpty()) base !in have else base !in bases
        }
    }
}
