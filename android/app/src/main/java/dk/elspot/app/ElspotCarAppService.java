package dk.elspot.app;

import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.model.Action;
import androidx.car.app.model.Pane;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Android Auto / AAOS entry point. The phone WebView pushes a small JSON snapshot
 * (ElspotBridge.write -> filesDir/car_snapshot.json) after every render; the head
 * unit shows it as a read-only pane: current all-in price, avg forecast error and
 * the next hours. No charts on the car screen - text rows only.
 */
public class ElspotCarAppService extends CarAppService {

    @NonNull
    @Override
    public androidx.car.app.validation.HostValidator createHostValidator() {
        return androidx.car.app.validation.HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
    }

    @NonNull
    @Override
    public Session onCreateSession() {
        return new Session() {
            @NonNull
            @Override
            public Screen onCreateScreen(@NonNull Intent intent) {
                return new SnapshotScreen(getCarContext());
            }
        };
    }

    static class SnapshotScreen extends Screen {
        SnapshotScreen(@NonNull CarContext carContext) {
            super(carContext);
        }

        @NonNull
        @Override
        public Template onGetTemplate() {
            List<Row> rows = new ArrayList<>();
            JSONObject snap = readSnapshot();
            if (snap == null) {
                rows.add(new Row.Builder()
                        .setTitle("Open elspot on the phone first")
                        .addText("Prices and forecast load there, then appear here")
                        .build());
            } else {
                try {
                    if (snap.has("now")) {
                        rows.add(new Row.Builder().setTitle("NOW (" + snap.optString("zone", "") + ")")
                                .addText(snap.optString("now")).build());
                    }
                    if (snap.has("avgErr")) {
                        rows.add(new Row.Builder().setTitle("AVG FORECAST ERROR")
                                .addText(snap.optString("avgErr")).build());
                    }
                    if (snap.has("cheapest")) {
                        rows.add(new Row.Builder().setTitle("CHEAPEST HOUR")
                                .addText(snap.optString("cheapest")).build());
                    }
                    JSONArray hours = snap.optJSONArray("hours");
                    if (hours != null) {
                        for (int i = 0; i < Math.min(hours.length(), 10); i++) {
                            JSONObject h = hours.getJSONObject(i);
                            rows.add(new Row.Builder().setTitle(h.optString("dk"))
                                    .addText(h.optString("v") + " kr/kWh").build());
                        }
                    }
                } catch (Exception ignored) {
                    rows.add(new Row.Builder().setTitle("No data").build());
                }
            }
            Pane.Builder pb = new Pane.Builder();
            for (Row r : rows) pb.addRow(r);
            Pane pane = pb.build();
            return new PaneTemplate.Builder(pane)
                    .setTitle("elspot " + (snap != null ? snap.optString("zone", "") : ""))
                    .setHeaderAction(Action.APP_ICON)
                    .build();
        }

        private JSONObject readSnapshot() {
            try {
                File f = new File(getCarContext().getFilesDir(), "car_snapshot.json");
                if (!f.exists()) return null;
                byte[] b = Files.readAllBytes(f.toPath());
                return new JSONObject(new String(b, StandardCharsets.UTF_8));
            } catch (Exception e) {
                return null;
            }
        }
    }
}
