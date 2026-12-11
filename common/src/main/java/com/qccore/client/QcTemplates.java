package com.qccore.client;

import com.qccore.QCCore;
import com.qccore.core.nbt.PlanCodec;
import com.qccore.core.nbt.PlanJson;
import com.qccore.core.plan.QcPlan;
import com.qccore.platform.QcPlatform;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * QC templates: saved plans in {@code <gameDir>/qccore/templates/<name>.qct.nbt}, gzip NBT
 * {@code {"qcTemplate":2,"plan":PlanCodec}}. A template is geometry only: its buildings keep their
 * template, design overrides and style <em>names</em>, its roads their style names, but every
 * style's blocks are stripped ({@link QcPlan#stripped()}). Stamping it adds empty styles the player
 * fills in the block chooser; a style of the same name already chosen in the plan is used as it is.
 * It is stored in its normal form (minimum cell {@code (0, 1, 0)}), so it can be stamped anywhere
 * and in any rotation. Version-1 templates (with a QCSimple palette) still load; the palette is ignored.
 *
 * <p>Plan files ({@code <name>.qcplan.json}, {@link PlanJson}, review #130) sit in the same folder and the
 * same list, named with their suffix: qckit writes one next to every QC Shorts build, and
 * {@link #export} writes the player's plan. Unlike a template, a plan file keeps its blocks: stamping it
 * brings its styles filled in (a style of the same name already in the plan still wins), and every role
 * stays the player's to change, as with a preset.
 */
public final class QcTemplates {
	private static final String SUFFIX = ".qct.nbt";
	/** The plan-file suffix; a plan file is listed under its file name, suffix included. */
	public static final String PLAN_SUFFIX = ".qcplan.json";

	private QcTemplates() {
	}

	public static Path dir() {
		return QcPlatform.gameDir().resolve("qccore").resolve("templates");
	}

	/** The template names, sorted; a missing folder is empty. */
	public static List<String> list() {
		Path dir = dir();
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		try (Stream<Path> files = Files.list(dir)) {
			return files.filter(Files::isRegularFile)
					.map(file -> file.getFileName().toString())
					.filter(name -> name.toLowerCase(Locale.ROOT).endsWith(SUFFIX) || isPlanFile(name))
					.map(name -> isPlanFile(name) ? name : name.substring(0, name.length() - SUFFIX.length()))
					.sorted()
					.toList();
		} catch (IOException e) {
			QCCore.LOGGER.warn("qccore: could not list {}: {}", dir, e.getMessage());
			return List.of();
		}
	}

	/** Saves the plan, normalised and with its blocks stripped, and returns the file. */
	public static Path save(String rawName, QcPlan plan) {
		CompoundTag tag = new CompoundTag();
		tag.putInt("qcTemplate", 2);
		tag.put("plan", PlanCodec.toNbt(plan.stripped().normalized()));
		Path file = dir().resolve(QcSchematics.normaliseName(rawName) + SUFFIX);
		try {
			Files.createDirectories(file.getParent());
			NbtIo.writeCompressed(tag, file.toFile());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return file;
	}

	/** Whether a listed name (or file name) is a plan file rather than a template. */
	public static boolean isPlanFile(String name) {
		return name.toLowerCase(Locale.ROOT).endsWith(PLAN_SUFFIX);
	}

	/**
	 * A loaded template: its normalised plan; for a plan file also what its maker built that QCCore
	 * leaves out (qckit's {@code unsupported} list, empty for a template).
	 */
	public record Template(String name, QcPlan plan, List<String> unsupported) {
		public Template(String name, QcPlan plan) {
			this(name, plan, List.of());
		}

		public boolean keepsBlocks() {
			return isPlanFile(name);
		}
	}

	public static Template load(String name) {
		if (isPlanFile(name)) {
			try {
				PlanJson.Read read = PlanJson.read(Files.readString(dir().resolve(name)));
				return new Template(name, read.plan().normalized(), read.unsupported());
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
		Path file = dir().resolve(name + SUFFIX);
		try {
			CompoundTag tag = NbtIo.readCompressed(file.toFile());
			QcPlan plan = PlanCodec.fromNbt(tag.getCompound("plan")).stripped().normalized();
			return new Template(name, plan);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Whether saving under {@code rawName} would replace an existing template. */
	public static boolean exists(String rawName) {
		return Files.exists(dir().resolve(QcSchematics.normaliseName(rawName) + SUFFIX));
	}

	/** The plan file name {@link #export} writes for {@code rawName}: normalised, with the suffix. */
	public static String planFileName(String rawName) {
		String name = QcSchematics.normaliseName(rawName);
		if (name.endsWith(PLAN_SUFFIX)) {
			name = name.substring(0, name.length() - PLAN_SUFFIX.length());
		}
		return (name.isEmpty() ? "qc_plan" : name) + PLAN_SUFFIX;
	}

	/** Whether exporting under {@code rawName} would replace an existing plan file. */
	public static boolean planExists(String rawName) {
		return Files.exists(dir().resolve(planFileName(rawName)));
	}

	/** Writes the plan, normalised and with its blocks, as a plan file qckit and QCCore read; returns the file. */
	public static Path export(String rawName, QcPlan plan) {
		Path file = dir().resolve(planFileName(rawName));
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, PlanJson.write(plan.normalized()));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return file;
	}

	public static void delete(String name) {
		try {
			Files.deleteIfExists(dir().resolve(isPlanFile(name) ? name : name + SUFFIX));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
