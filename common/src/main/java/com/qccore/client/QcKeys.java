package com.qccore.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** The thirteen editor keybindings; {@link QcInteraction#onClientTick} pumps all of them. */
public final class QcKeys {
	public static final String CATEGORY = "key.categories.qccore";

	/** Toggle the in-world editor (entering captures the anchor, leaving keeps the layout). */
	public static KeyMapping editor;
	/** Move the session anchor to the crosshair. */
	public static KeyMapping reanchor;
	/** Copy the cursor layer into layer + 1. */
	public static KeyMapping duplicateLayer;
	/** Open {@link QcSaveScreen} (export the plan as a structure {@code .nbt}). */
	public static KeyMapping save;
	/** Send the whole plan to the server to be applied to the world. */
	public static KeyMapping build;
	/** Open {@link QcConfigScreen}. */
	public static KeyMapping config;
	/** Toggle {@link QcClientState#overlayVisible}. */
	public static KeyMapping overlay;
	/** Open {@link QcToolsScreen}: tools, shapes, components, modifiers, plan. */
	public static KeyMapping tools;
	/** Cycle the build shape. */
	public static KeyMapping shape;
	/** Cycle the tool. */
	public static KeyMapping tool;
	/** Undo the last plan edit; with Shift, redo. */
	public static KeyMapping undo;
	/** Turn the template a quarter clockwise. */
	public static KeyMapping rotate;
	/** Toggle the ghost-block preview of the plan. */
	public static KeyMapping preview;

	private QcKeys() {
	}

	/**
	 * Creates the thirteen keybindings once and returns them; the loader glue registers the list with
	 * its key-mapping API (Fabric {@code KeyBindingHelper}, Forge {@code RegisterKeyMappingsEvent}).
	 */
	public static List<KeyMapping> create() {
		if (editor != null) {
			return ALL;
		}
		editor = register("key.qccore.editor", GLFW.GLFW_KEY_G);
		reanchor = register("key.qccore.reanchor", UNBOUND);
		duplicateLayer = register("key.qccore.duplicate_layer", UNBOUND);
		save = register("key.qccore.save", UNBOUND);
		build = register("key.qccore.build", GLFW.GLFW_KEY_K);
		config = register("key.qccore.config", UNBOUND);
		overlay = register("key.qccore.overlay", UNBOUND);
		tools = register("key.qccore.tools", GLFW.GLFW_KEY_B);
		shape = register("key.qccore.shape", GLFW.GLFW_KEY_V);
		tool = register("key.qccore.tool", GLFW.GLFW_KEY_N);
		undo = register("key.qccore.undo", GLFW.GLFW_KEY_Z);
		rotate = register("key.qccore.rotate", UNBOUND);
		preview = register("key.qccore.preview", UNBOUND);
		return ALL;
	}

	private static final List<KeyMapping> ALL = new ArrayList<>();

	/**
	 * The key bound to {@code mapping} as messages and tooltips should name it ("K", "RMB"), read from the
	 * live binding so a key changed in Controls is named right; {@code null} when it is unbound, or before
	 * the keys are created (unit tests). Text must never name a default key letter directly.
	 */
	public static String name(KeyMapping mapping) {
		if (mapping == null || mapping.isUnbound()) {
			return null;
		}
		return mapping.getTranslatedKeyMessage().getString()
				.replace("Left Button", "LMB").replace("Right Button", "RMB").replace("Middle Button", "MMB");
	}

	/** {@link #name}, or {@code fallback} (the button that does the same) when the key is unbound. */
	public static String nameOr(KeyMapping mapping, String fallback) {
		String name = name(mapping);
		return name == null ? fallback : name;
	}

	/** {@code " (K)"} to end a tooltip with its key, or {@code ""} when the key is unbound. */
	public static String paren(KeyMapping mapping) {
		String name = name(mapping);
		return name == null ? "" : " (" + name + ")";
	}

	/**
	 * No default key (#110, the user's 11-25 direction: fewer default keys, assign the rest in Controls).
	 * Only the keys pressed while aiming are bound; every unbound action has a tools-screen button.
	 */
	private static final int UNBOUND = InputConstants.UNKNOWN.getValue();

	private static KeyMapping register(String translationKey, int key) {
		KeyMapping mapping = new KeyMapping(translationKey, InputConstants.Type.KEYSYM, key, CATEGORY);
		ALL.add(mapping);
		return mapping;
	}
}
