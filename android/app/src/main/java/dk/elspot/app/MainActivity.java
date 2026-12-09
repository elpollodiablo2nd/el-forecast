package dk.elspot.app;

import android.os.Bundle;
import android.webkit.JavascriptInterface;

import com.getcapacitor.BridgeActivity;

import java.io.File;
import java.io.FileWriter;

public class MainActivity extends BridgeActivity {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // WebView -> Android Auto bridge: the page pushes a JSON snapshot after every
        // render; ElspotCarAppService reads it from filesDir on the head unit.
        this.bridge.getWebView().addJavascriptInterface(new CarSnapshotBridge(this), "ElspotBridge");
    }

    static class CarSnapshotBridge {
        private final File file;

        CarSnapshotBridge(android.content.Context ctx) {
            this.file = new File(ctx.getFilesDir(), "car_snapshot.json");
        }

        @JavascriptInterface
        public void write(String json) {
            try (FileWriter w = new FileWriter(file)) {
                w.write(json);
            } catch (Exception ignored) {
            }
        }
    }
}
