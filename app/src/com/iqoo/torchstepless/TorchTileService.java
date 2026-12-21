package com.iqoo.torchstepless;

import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import java.util.Locale;

public class TorchTileService extends TileService implements TorchController.Listener {

    private TorchController ctrl;

    @Override
    public void onStartListening() {
        super.onStartListening();
        ctrl = TorchController.get(this);
        ctrl.addListener(this);
        updateTile();
    }

    @Override
    public void onStopListening() {
        if (ctrl != null) ctrl.removeListener(this);
        super.onStopListening();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (ctrl == null) ctrl = TorchController.get(this);
        // Short tap opens the bottom floating slider right over QS (toggles or adjusts smoothly!)
        Intent i = new Intent(this, OverlaySliderActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                    this, 0, i, android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            startActivityAndCollapse(pi);
        } else {
            startActivityAndCollapse(i);
        }
    }

    @Override
    public void onStateChanged() {
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null || ctrl == null) return;
        tile.setState(ctrl.isOn ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(ctrl.isOn
                ? (ctrl.unlockLow && ctrl.percent < TorchController.PCT_MAIN_MIN
                        ? "无级手电 · 月光"
                        : String.format(Locale.US, "无级手电 %.0f%%", ctrl.percent))
                : "无级手电");
        tile.updateTile();
    }
}
