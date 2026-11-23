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

public class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;
    private EventAdapter adapter;
    private GateRepository repo = GateRepository.getInstance();



    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        EdgeToEdge.enable(this);

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
        }

        GateNotifications.ensureChannel(this);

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
        binding.swipe.setOnRefreshListener(() -> repo.refresh());

        //OBSERVERS
        repo.getState().observe(this, state -> {
            String raw = state == null ? "UNKNOWN" : state.getState();
            int color = GateUi.stateColor(this, raw);

            binding.stateText.setText(GateUi.stateLabel(this, raw));
            binding.stateDot.setBackgroundTintList(ColorStateList.valueOf(color));
            binding.stateText.setTextColor(color);
            binding.stateSubtitle.setText(GateUi.stateSubtitle(this, raw));

            if (state == null || state.getTs() <= 0) {
                binding.lastUpdated.setVisibility(View.GONE);
            } else {
                binding.lastUpdated.setVisibility(View.VISIBLE);
                binding.lastUpdated.setText(getString(R.string.updated, GateUi.relativeTime(state.getTs())));
            }
        });

        repo.getEvents().observe(this, list -> {
            List<GateEvent> safe = list == null ? Collections.emptyList() : list;
            adapter.submitList(safe);

            int count = safe.size();
            binding.eventCount.setText(String.valueOf(count));
            binding.emptyState.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        });

        repo.getLoading().observe(this, loading -> {
            if (!Boolean.TRUE.equals(loading)) {
                binding.swipe.setRefreshing(false);
            }
        });

        repo.getError().observe(this, failed -> {
            if (Boolean.TRUE.equals(failed)) {
                Snackbar.make(binding.getRoot(), R.string.refresh_failed, Snackbar.LENGTH_SHORT).show();
                repo.clearError();
            }
        });

        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        repo.refresh();
    }
}