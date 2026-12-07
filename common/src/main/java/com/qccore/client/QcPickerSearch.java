package com.qccore.client;

import java.util.List;
import java.util.Locale;

/** The block picker's id rules, registry-free so JUnit can test them. */
final class QcPickerSearch {
	private QcPickerSearch() {
	}

	/** {@code id} as the grid lists it: no state, and no namespace for vanilla blocks; {@code null} for a blank id. */
	static String listed(String id) {
		if (id == null || id.isBlank()) {
			return null;
		}
		String bare = id.trim().toLowerCase(Locale.ROOT);
		int state = bare.indexOf('[');
		if (state >= 0) {
			bare = bare.substring(0, state);
		}
		return bare.startsWith("minecraft:") ? bare.substring("minecraft:".length()) : bare;
	}
}
