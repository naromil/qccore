package com.qccore.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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
}
