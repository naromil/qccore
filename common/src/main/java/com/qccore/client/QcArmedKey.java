package com.qccore.client;

/**
 * A key whose action can't be undone takes two presses: the first arms it (the HUD says what a second
 * press will do) and a second press within the window carries it out.
 *
 * <p>A held key is one press. Vanilla's keyboard handler turns the operating system's key-repeat
 * events into clicks as well ({@code action != 0} reaches {@code KeyMapping.click}), so a key held
 * for about half a second would otherwise arm and then confirm itself. A press only counts after the
 * key was seen up at the end of a tick ({@link #endTick}), as {@link QcUseGate} does for the use key.
 *
 * <p>Registry-free so JUnit can drive it.
 */
final class QcArmedKey {
	private final int window;
	private int armTicks;
	/** Whether the key was down at the end of the previous tick, or a press was taken this tick. */
	private boolean held;

	/** {@code window}: ticks in which a second press confirms (as long as the HUD shows the prompt). */
	QcArmedKey(int window) {
		this.window = window;
	}

	/** Whether this click is a fresh press, not a repeat of a held key; takes the press. */
	boolean fresh() {
		if (this.held) {
			return false;
		}
		this.held = true;
		return true;
	}

	/** Whether this press confirms an armed action (and disarms it); otherwise arms it. */
	boolean confirm() {
		if (this.armTicks > 0) {
			this.armTicks = 0;
			return true;
		}
		this.armTicks = this.window;
		return false;
	}

	void disarm() {
		this.armTicks = 0;
	}

	/** Called at the end of every client tick with the key's state: a release makes the next press fresh. */
	void endTick(boolean down) {
		this.held = down;
		if (this.armTicks > 0) {
			this.armTicks--;
		}
	}
}
