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

	/**
	 * Whether the grid shows {@code id} for the search text {@code query}. The query is read as {@link #listed} reads
	 * an id, so a full id typed or pasted ("minecraft:stone_bricks", one with a state) finds the block the grid lists.
	 */
	static boolean matches(String id, String query) {
		String needle = listed(query);
		return needle == null || needle.isEmpty() || id.contains(needle);
	}

	/** The block Enter picks for {@code query} among {@code matches}: the whole id typed, or the only match. */
	static String enterPick(String query, List<String> matches) {
		String typed = listed(query);
		if (typed != null && matches.contains(typed)) {
			return typed;
		}
		return matches.size() == 1 ? matches.get(0) : null;
	}
}
