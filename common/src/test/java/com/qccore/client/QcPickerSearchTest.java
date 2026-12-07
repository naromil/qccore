package com.qccore.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class QcPickerSearchTest {
	@Test
	void listedDropsVanillaNamespaceAndState() {
		assertEquals("stone_bricks", QcPickerSearch.listed("minecraft:stone_bricks"));
		assertEquals("oak_stairs", QcPickerSearch.listed(" minecraft:oak_stairs[facing=north,half=top] "));
		assertEquals("create:andesite_casing", QcPickerSearch.listed("create:andesite_casing"));
		assertEquals("spruce_log", QcPickerSearch.listed("Spruce_Log"));
		assertNull(QcPickerSearch.listed(""));
		assertNull(QcPickerSearch.listed(null));
	}

	@Test
	void enterPicksTheWholeIdTypedEvenAmongSeveralMatches() {
		List<String> matches = List.of("stone", "stone_bricks", "stone_slab");
		assertEquals("stone", QcPickerSearch.enterPick("stone", matches));
		assertEquals("stone_bricks", QcPickerSearch.enterPick("minecraft:stone_bricks", matches));
	}

	@Test
	void enterPicksTheOnlyMatchOrNothing() {
		assertEquals("lantern", QcPickerSearch.enterPick("lant", List.of("lantern")));
		assertNull(QcPickerSearch.enterPick("ston", List.of("stone", "stone_bricks")));
		assertNull(QcPickerSearch.enterPick("zzz", List.of()));
		assertNull(QcPickerSearch.enterPick("", List.of("stone", "dirt")));
	}

	@Test
	void searchReadsAFullIdAsTheGridListsIt() {
		assertTrue(QcPickerSearch.matches("stone_bricks", "minecraft:stone_bricks"));
		assertTrue(QcPickerSearch.matches("stone_bricks", "minecraft:stone"));
		assertTrue(QcPickerSearch.matches("oak_stairs", "minecraft:oak_stairs[facing=north]"));
		assertTrue(QcPickerSearch.matches("create:andesite_casing", "create:andesite"));
		assertTrue(QcPickerSearch.matches("stone", "Stone "));
		assertTrue(QcPickerSearch.matches("stone", ""));
		assertTrue(QcPickerSearch.matches("stone", "minecraft:"));
		assertFalse(QcPickerSearch.matches("dirt", "minecraft:stone"));
	}

	@Test
	void enterPicksAFullIdTypedWithItsNamespace() {
		List<String> all = List.of("stone", "stone_bricks", "stone_slab", "dirt");
		List<String> matches = all.stream().filter(id -> QcPickerSearch.matches(id, "minecraft:stone")).toList();
		assertEquals(List.of("stone", "stone_bricks", "stone_slab"), matches);
		assertEquals("stone", QcPickerSearch.enterPick("minecraft:stone", matches));
	}
}
