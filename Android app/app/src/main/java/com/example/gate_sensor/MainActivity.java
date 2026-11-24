package com.example.gate_sensor;

import android.Manifest;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.gate_sensor.databinding.ActivityMainBinding;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.Collections;
import java.util.List;

/**
 * Main screen for the gate monitor.
 *
 * <p>Binds the state card and recent-events list to {@link GateRepository}
 * LiveData, handles pull-to-refresh, and performs notification/channel setup.
 * Data loading is delegated to the repository; this class only renders it.
 */
public class MainActivity extends AppCompatActivity {

    /** View binding for activity_main.xml. */
    private ActivityMainBinding binding;

    /** Adapter backing the recent-events RecyclerView. */
    private EventAdapter adapter;

    /** Process-wide repository; the activity observes it and triggers refreshes. */
    private final GateRepository repo = GateRepository.getInstance();

    /**
     * Wires the view, notification setup, and repository observers.
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Draw behind system bars; insets are applied to the root below.
        EdgeToEdge.enable(this);

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Android 13+ requires a runtime permission for notifications.
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
        }

        // The channel must exist before a background push can be displayed.
        GateNotifications.ensureChannel(this);

        // register() is idempotent and triggers onRegistered(), which uploads the FID.
        FirebaseMessaging.getInstance().register()
                .addOnCompleteListener(task -> {
                    if (!task.isSuccessful()) {
                        Log.w("FCM", "register() failed", task.getException());
                    }
                });

        adapter = new EventAdapter();
        binding.eventsList.setLayoutManager(new LinearLayoutManager(this));
        binding.eventsList.setHasFixedSize(true);
        binding.eventsList.setAdapter(adapter);
        // Pull-to-refresh uses the same coalesced refresh as onResume and FCM.
        binding.swipe.setOnRefreshListener(() -> repo.refresh());

        // Keep the UI in sync with the repository's LiveData.
        repo.getState().observe(this, state -> {
            // Null means the server has no events yet; render it as UNKNOWN.
            String raw = state == null ? "UNKNOWN" : state.getState();
            int color = GateUi.stateColor(this, raw);

            // Use the raw state for lookups and the localized label for display.
            binding.stateText.setText(GateUi.stateLabel(this, raw));
            binding.stateDot.setBackgroundTintList(ColorStateList.valueOf(color));
            binding.stateText.setTextColor(color);
            binding.stateSubtitle.setText(GateUi.stateSubtitle(this, raw));

            // Hide the timestamp when the event has no time.
            if (state == null || state.getTs() <= 0) {
                binding.lastUpdated.setVisibility(View.GONE);
            } else {
                binding.lastUpdated.setVisibility(View.VISIBLE);
                binding.lastUpdated.setText(getString(R.string.updated, GateUi.relativeTime(state.getTs())));
            }
        });

        repo.getEvents().observe(this, list -> {
            // Null-safe: an empty or failed fetch still clears the list.
            List<GateEvent> safe = list == null ? Collections.emptyList() : list;
            adapter.submitList(safe);

            // Keep the count and empty-state overlay in sync with the list.
            int count = safe.size();
            binding.eventCount.setText(String.valueOf(count));
            binding.emptyState.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        });

        repo.getLoading().observe(this, loading -> {
            // Only stop the spinner when loading finishes; automatic refreshes are silent.
            if (!Boolean.TRUE.equals(loading)) {
                binding.swipe.setRefreshing(false);
            }
        });

        repo.getError().observe(this, failed -> {
            // Boolean flag: show once, then clear so the next failure can emit.
            if (Boolean.TRUE.equals(failed)) {
                Snackbar.make(binding.getRoot(), R.string.refresh_failed, Snackbar.LENGTH_SHORT).show();
                repo.clearError();
            }
        });

        // Apply system-bar padding so content avoids the status and navigation bars.
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    /**
     * Refreshes state and history whenever the screen returns to the foreground.
     */
    @Override
    protected void onResume() {
        super.onResume();
        // Covers missed pushes and returning from a notification tap.
        repo.refresh();
    }
}