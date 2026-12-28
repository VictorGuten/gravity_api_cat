package com.catstope.gravityclimb.client;

/**
 * Флаг «сейчас рисуется модель в интерфейсе (инвентарь)» - там поворот лазания не применяется.
 * The flag "a model is being drawn in the interface (inventory)" - the climbing turn is not applied there.
 */
public final class GuiEntityRender {
    private GuiEntityRender() {}

    private static int depth;

    /**
     * Начало отрисовки модели в интерфейсе.
     * Start of drawing a model in the interface.
     */
    public static void begin() {
        depth++;
    }

    /**
     * Конец отрисовки модели в интерфейсе.
     * End of drawing a model in the interface.
     */
    public static void end() {
        if (depth > 0) {
            depth--;
        }
    }

    /**
     * Идёт ли сейчас отрисовка модели в интерфейсе.
     * Whether a model is being drawn in the interface now.
     */
    public static boolean active() {
        return depth > 0;
    }
}
