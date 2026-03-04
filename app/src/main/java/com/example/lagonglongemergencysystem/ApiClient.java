package com.example.lagonglongemergencysystem;

import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;

public class ApiClient {
    // Single point of change for the API URL
    public static final String BASE_URL = BuildConfig.BASE_URL;

    private static OkHttpClient client;

    public static synchronized OkHttpClient getClient() {
        if (client == null) {
            client = new OkHttpClient.Builder()
                    .connectTimeout(60, TimeUnit.SECONDS)
                    .writeTimeout(120, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .build();
        }
        return client;
    }
}