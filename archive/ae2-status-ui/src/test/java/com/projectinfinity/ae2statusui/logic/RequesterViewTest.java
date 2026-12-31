package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RequesterViewTest {
    private static RequesterView.Entry<String> entry(long pos, int slot, String key, String name,
                                                     RequesterStatus status, boolean on) {
        return new RequesterView.Entry<>(new RequesterView.Id("minecraft:overworld", pos, slot), key, name,
                key.substring(0, key.indexOf(':')), status, status.problem(0), on);
    }

    private final RequesterView<String> view = new RequesterView<>(List.of(
            entry(2, 0, "minecraft:blackstone", "Blackstone", RequesterStatus.STOCKED, true),
            entry(1, 5, "minecraft:blackstone", "Blackstone", RequesterStatus.STOCKED, true),
            entry(1, 2, "minecraft:blackstone{a:1}", "Blackstone", RequesterStatus.MISSING, true),
            entry(3, 0, "mekanism:brine", "brine", RequesterStatus.CRAFTING, false),
            entry(3, 1, "minecraft:apple", "Apple", RequesterStatus.OFF, false)));

    private static List<String> ids(List<RequesterView.Entry<String>> entries) {
        return entries.stream().map(e -> e.id().pos() + "/" + e.id().slot()).toList();
    }

    @Test
    void sortsByNameThenPositionThenSlot() {
        assertEquals(List.of("3/1", "1/2", "1/5", "2/0", "3/0"), ids(view.all()));
    }

    @Test
    void searchesNameOrMod() {
        assertEquals(List.of("1/2", "1/5", "2/0"), ids(view.shown(RequesterView.Filter.ALL, " BLACK ", null)));
        assertEquals(List.of("3/0"), ids(view.shown(RequesterView.Filter.ALL, "@mek", null)));
        assertEquals(List.of(), ids(view.shown(RequesterView.Filter.ALL, "mekanism", null)));
    }

    @Test
    void chipsFilterAndCount() {
        assertEquals(5, view.count(RequesterView.Filter.ALL));
        assertEquals(1, view.count(RequesterView.Filter.PROBLEMS));
        assertEquals(1, view.count(RequesterView.Filter.CRAFTING));
        assertEquals(2, view.count(RequesterView.Filter.OFF));
        assertEquals(List.of("3/1", "3/0"), ids(view.shown(RequesterView.Filter.OFF, "", null)));
    }

    @Test
    void duplicatesAreEqualKeysOnly() {
        assertEquals(2, view.sameKey("minecraft:blackstone"));
        assertEquals(1, view.sameKey("minecraft:blackstone{a:1}"));
        assertEquals(List.of("1/5", "2/0"),
                ids(view.shown(RequesterView.Filter.ALL, "", "minecraft:blackstone")));
    }

    @Test
    void heldRowsStayInOrderAndGoneOnesDrop() {
        Set<RequesterView.Id> held = Set.of(new RequesterView.Id("minecraft:overworld", 2, 0),
                new RequesterView.Id("minecraft:overworld", 3, 1), new RequesterView.Id("minecraft:overworld", 9, 0));
        assertEquals(List.of("3/1", "2/0"), ids(view.still(held)));
    }

    @Test
    void selectionIsCutToShownRows() {
        Set<RequesterView.Id> selected = new HashSet<>();
        view.all().forEach(e -> selected.add(e.id()));
        RequesterView.retainShown(selected, view.shown(RequesterView.Filter.CRAFTING, "", null));
        assertEquals(Set.of(new RequesterView.Id("minecraft:overworld", 3, 0)), selected);
    }
}
