package org.openreunion.media.presentation;

/** Renders a rotating catalogue model. Each view owns its scanline history independently of cached geometry. */
public final class InfoBuyViewport {
    private final VecSpanRasteriser raster = new VecSpanRasteriser();
    private PreparedVecModel previous;
    private InfoBuyModelRenderer renderer;
    private int product;
    private int frame = -1;

    /** Discards the current pose and selection while retaining viewport storage for the next product. */
    public void reset() {
        previous = null;
        renderer = null;
        frame = -1;
    }

    /** Draws a blue flat-shaded frame. Repainting a tick must not advance the outline history. */
    public void render(IndexedCanvas canvas, VgaDac dac, PreparedVecModel model, int ordinal, int tick) {
        if (ordinal < 1 || ordinal > 35) {
            throw new IllegalArgumentException("Expected product 1..35");
        }
        for (int i = 0; i < 48; i++) {
            dac.setSceneColour(0xC0 + i, 0, 0, 10 + i * 40 / 48);
        }
        int step = Math.floorMod(tick, 1080);
        if (previous != model || product != ordinal) {
            renderer = new InfoBuyModelRenderer(model.solidParts(), ordinal);
            previous = model;
            product = ordinal;
            raster.resetEdges();
            frame = -1;
        }
        if (frame != step) {
            raster.beginFrame();
            renderer.draw(raster, step);
            frame = step;
        }
        raster.present(canvas);
    }
}
