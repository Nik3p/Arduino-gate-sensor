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

public final class GateRepository {
    private static GateRepository instance;
    private final MutableLiveData<GateEvent> state = new MutableLiveData<>();
    private final MutableLiveData<List<GateEvent>> events = new MutableLiveData<>();
    private final OkHttpClient client = new OkHttpClient();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean refreshing = new AtomicBoolean(false);
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> error = new MutableLiveData<>(false);

    private GateRepository() {}

    public static synchronized GateRepository getInstance() {
        if (instance == null)
            instance = new GateRepository();
        return instance;
    }

    public  LiveData<GateEvent> getState() {return state;}
    public LiveData<List<GateEvent>> getEvents() {return events;}
    public LiveData<Boolean> getLoading() { return loading; }
    public LiveData<Boolean> getError() { return error; }
    public void clearError() { error.setValue(false); }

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

            if ("UNKNOWN".equals(s))
                return null;
            return new GateEvent(s,ts);

        }
    }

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

            for (int i=0; i<arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);

                String s = obj.getString("state");
                long ts = obj.isNull("ts") ? 0 : obj.getLong("ts");

                result.add(new GateEvent(s,ts));
            }
            return result;

        }
    }

    public void refresh() {
        if (!refreshing.compareAndSet(false, true))
            return;
        loading.postValue(true);

        executor.execute(() -> {
            try {
                GateEvent result = fetchState();
                List<GateEvent> list = fetchEvents(50);

                state.postValue(result);
                events.postValue(Collections.unmodifiableList(list));

                Log.d("GATE", result == null ? "UNKNOWN" : result.getState() + " " + result.getTs());
            } catch (Exception e) {
                Log.w("GATE","refresh failed",e);
                error.postValue(true);
            } finally {
                refreshing.set(false);
                loading.postValue(false);
            }
        });
    }



}
