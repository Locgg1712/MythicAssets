package dev.mythicassets.paper;

import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("contract")
class GiveCommandContractTest {

    @Test
    void computesAvailableCapacityAcrossEmptyAndMatchingSlotsWithoutPartialGrant() {
        ItemStack sample = mock(ItemStack.class);

        ItemStack partialMatch = mock(ItemStack.class);
        when(partialMatch.isEmpty()).thenReturn(false);
        when(partialMatch.isSimilar(sample)).thenReturn(true);
        when(partialMatch.getAmount()).thenReturn(60);

        ItemStack differentItem = mock(ItemStack.class);
        when(differentItem.isEmpty()).thenReturn(false);
        when(differentItem.isSimilar(sample)).thenReturn(false);

        ItemStack[] fullExceptFour = new ItemStack[] {partialMatch, differentItem};
        assertEquals(4, PaperItemFactory.computeAvailableCapacity(fullExceptFour, sample, 64));

        ItemStack[] withEmpty = new ItemStack[] {partialMatch, null, differentItem};
        assertEquals(68, PaperItemFactory.computeAvailableCapacity(withEmpty, sample, 64));
    }

    @Test
    void rejectsZeroAndNegativeAmountsBeforeTouchingPlayer() {
        PaperItemFactory factory = new PaperItemFactory(null, "mythicassets");
        PaperItemFactory.GiveResult r0 = factory.giveItemSafely(mock(org.bukkit.entity.Player.class), null, null, null, 0);
        PaperItemFactory.GiveResult rNeg = factory.giveItemSafely(mock(org.bukkit.entity.Player.class), null, null, null, -5);
        assertFalse(r0.success());
        assertFalse(rNeg.success());
    }
}
