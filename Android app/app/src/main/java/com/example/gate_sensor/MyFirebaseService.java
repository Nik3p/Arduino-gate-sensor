package com.example.gate_sensor;

import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public class MyFirebaseService extends FirebaseMessagingService {

    public void sendRegistrationToServer(String installationId) {
        OkHttpClient client = new OkHttpClient();

        RequestBody body = RequestBody.create(
                installationId,
                MediaType.parse("text/plain"));

        Request request = new Request.Builder()
                .url(BuildConfig.SERVER_URL + "/register")
                .addHeader("X-Register-Token", BuildConfig.REGISTER_TOKEN)
                .post(body)
                .build();

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                Log.w("FCM", "register failed", e);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
                Log.d("FCM", "register status: "+ response.code());
                response.close();
            }
        });
    }

    @Override
    public void onRegistered(@NonNull String installationId) {
        Log.d("FCM", "Registered installation ID: " + installationId);

        // Send the Firebase Installation ID to your app server.
        sendRegistrationToServer(installationId);
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        Log.d("GATE", "received: " + remoteMessage.getData());
        GateRepository.getInstance().refresh();
    }

}
