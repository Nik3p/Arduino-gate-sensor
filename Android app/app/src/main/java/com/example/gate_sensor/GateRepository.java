package com.example.gate_sensor;

import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Single source of truth for the gate's current state and recent history.
 *
 * <p>Refreshes run one at a time on a background executor, and results are
 * exposed as LiveData. Data is fetched from the server on each refresh and is
 * not cached locally, so observers keep the last successful values until the
 * next refresh completes.
 */
public final class GateRepository {
    /** Lazily initialized singleton, guarded by {@link #getInstance()}. */
    private static GateRepository instance;

    /** Latest state; null means UNKNOWN (no events yet). */
    private final MutableLiveData<GateEvent> state = new MutableLiveData<>();

    /** Recent events, newest first; published as an unmodifiable list. */
    private final MutableLiveData<List<GateEvent>> events = new MutableLiveData<>();

    /** Shared HTTP client; one instance is safe to reuse across requests. */
    private final OkHttpClient client = new OkHttpClient();

    /** Single worker for network I/O, keeping requests ordered and off the main thread. */
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    /** Coalesces refreshes; overlapping calls are dropped, not queued. */
    private final AtomicBoolean refreshing = new AtomicBoolean(false);

    /** True while an accepted refresh is running. */
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);

    /** True after a failed refresh; reset by clearError() so a later failure can emit. */
    private final MutableLiveData<Boolean> error = new MutableLiveData<>(false);

    /** Use {@link #getInstance()}; construction is private to enforce the singleton. */
    private GateRepository() {}

    /** Returns the process-wide repository instance. */
    public static synchronized GateRepository getInstance() {
        if (instance == null)
            instance = new GateRepository();
        return instance;
    }

    /** Returns the latest state; null represents UNKNOWN. */
    public  LiveData<GateEvent> getState() {return state;}

    /** Returns recent events in newest-first order; may be empty. */
    public LiveData<List<GateEvent>> getEvents() {return events;}

    /** Returns whether a refresh is currently running. */
    public LiveData<Boolean> getLoading() { return loading; }

    /** Returns the one-shot refresh failure flag. */
    public LiveData<Boolean> getError() { return error; }

    /** Clears the failure flag so a later failure can trigger observers again. */
    public void clearError() { error.setValue(false); }

    /**
     * Fetches the current state from /state.
     *
     * @return latest event, or null when the server reports UNKNOWN
     * @throws IOException on request failure or a non-2xx response
     * @throws JSONException on invalid JSON
     */
    private GateEvent fetchState() throws IOException, JSONException {
        Request request = new Request.Builder()
                .url(BuildConfig.SERVER_URL + "/state")
                .addHeader("X-Register-Token", BuildConfig.REGISTER_TOKEN)
                .build();

        try (Response response = client.newCall(request).execute())  {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code());
            }
            String text = response.body() != null ? response.body().string() : "";
            JSONObject obj = new JSONObject(text);

            String s = obj.getString("state");
            long ts = obj.isNull("ts") ? 0 : obj.getLong("ts");

            // UNKNOWN is represented as null so the UI can use the same empty-state path.
            if ("UNKNOWN".equals(s))
                return null;
            return new GateEvent(s,ts);

        }
    }

    /**
     * Fetches recent events from /events.
     *
     * @param limit maximum number of events to request
     * @return events in newest-first order
     * @throws IOException on request failure or a non-2xx response
     * @throws JSONException on invalid JSON
     */
    private List<GateEvent> fetchEvents(int limit) throws IOException, JSONException {
        Request request = new Request.Builder()
                .url(BuildConfig.SERVER_URL + "/events?limit=" + limit)
                .addHeader("X-Register-Token", BuildConfig.REGISTER_TOKEN)
                .build();

        try (Response response = client.newCall(request).execute())  {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code());
            }
            String text = response.body() != null ? response.body().string() : "";
            JSONArray arr = new JSONArray(text);

            ArrayList<GateEvent> result = new ArrayList<>();

            // Server returns newest first; preserve that order for the RecyclerView.
            for (int i=0; i<arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);

                String s = obj.getString("state");
                long ts = obj.isNull("ts") ? 0 : obj.getLong("ts");

                result.add(new GateEvent(s,ts));
            }
            return result;

        }
    }

    /**
     * Refreshes state and history.
     *
     * <p>If a refresh is already running, returns immediately without queueing
     * another. Accepted refreshes set loading before scheduling work and always
     * clear it in finally. Failures set error.
     */
    public void refresh() {
        // Drop overlapping refreshes; do not queue them.
        if (!refreshing.compareAndSet(false, true))
            return;
        loading.postValue(true); // Mark the accepted refresh before scheduling work.

        executor.execute(() -> {
            try {
                GateEvent result = fetchState();
                List<GateEvent> list = fetchEvents(50);

                // postValue: this runs on the executor, not the main thread.
                state.postValue(result);
                events.postValue(Collections.unmodifiableList(list));

                Log.d("GATE", result == null ? "UNKNOWN" : result.getState() + " " + result.getTs());
            } catch (Exception e) {
                // Any network or parse failure becomes a single UI error.
                Log.w("GATE","refresh failed",e);
                error.postValue(true);
            } finally {
                // Always release the guard and clear loading, even on failure.
                refreshing.set(false);
                loading.postValue(false);
            }
        });
    }



}
