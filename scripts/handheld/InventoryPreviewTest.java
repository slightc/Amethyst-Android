import org.angelauramc.preview.InventoryPreview;

import java.util.concurrent.CompletableFuture;

/** Run with java -ea and the generated inventory_preview.jar on the classpath. */
public final class InventoryPreviewTest {
    public static void main(String[] args) {
        assert InventoryPreviewTest.class.desiredAssertionStatus();
        assert InventoryPreview.showFlight(true);
        assert !InventoryPreview.glidingPreview();
        InventoryPreview.wrap(() -> {
            assert !InventoryPreview.showFlight(false);
            assert !InventoryPreview.glidingPreview();
            assert !InventoryPreview.showFlight(true);
            assert InventoryPreview.glidingPreview();
            assert CompletableFuture.supplyAsync(() -> InventoryPreview.showFlight(true)).join();
            InventoryPreview.wrap(() -> {
                assert !InventoryPreview.glidingPreview();
                assert !InventoryPreview.showFlight(false);
            }).run();
            assert InventoryPreview.glidingPreview();
        }).run();
        assert InventoryPreview.showFlight(true);

        RuntimeException failure = new RuntimeException("simulated render failure");
        try {
            InventoryPreview.wrap(() -> {
                assert !InventoryPreview.showFlight(true);
                throw failure;
            }).run();
            throw new AssertionError("render failure was swallowed");
        } catch (RuntimeException e) {
            assert e == failure;
        }
        assert !InventoryPreview.glidingPreview();
        assert InventoryPreview.showFlight(true);
        System.out.println("PASS: normal pose, gliding, nested draw, other thread and exceptional exit");
    }
}
