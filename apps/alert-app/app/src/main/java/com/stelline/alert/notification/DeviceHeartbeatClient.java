package com.stelline.alert.notification;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class DeviceHeartbeatClient {

    private static final String ENDPOINT_PATH = "/api/v1/notifications/heartbeat";
    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final int READ_TIMEOUT_MILLIS = 10_000;
    private static final int MAX_RESPONSE_LENGTH = 1_000;

    private DeviceHeartbeatClient() {
    }

    public static boolean send(String serverBaseUrl, JSONObject payload) {
        return send(serverBaseUrl, payload, "");
    }

    public static boolean send(
            String serverBaseUrl,
            JSONObject payload,
            String apiToken
    ) {
        if (serverBaseUrl == null || serverBaseUrl.trim().isEmpty()) {
            return false;
        }

        HttpURLConnection connection = null;
        try {
            URL endpoint = endpointUrl(serverBaseUrl);
            connection = (HttpURLConnection) endpoint.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
            connection.setReadTimeout(READ_TIMEOUT_MILLIS);
            connection.setDoOutput(true);
            connection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=UTF-8"
            );
            connection.setRequestProperty("Accept", "application/json");
            if (apiToken != null && !apiToken.trim().isEmpty()) {
                connection.setRequestProperty(
                        "Authorization",
                        "Bearer " + apiToken.trim()
                );
            }

            byte[] requestBody = payload.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(requestBody.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(requestBody);
            }

            int statusCode = connection.getResponseCode();
            readResponseBody(connection, statusCode);
            return statusCode >= 200 && statusCode < 300;
        } catch (Exception exception) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static URL endpointUrl(String serverBaseUrl) throws MalformedURLException {
        String normalized = serverBaseUrl.trim().replaceFirst("/+$", "");
        URL endpoint = new URL(normalized + ENDPOINT_PATH);
        String protocol = endpoint.getProtocol();
        if (!"http".equals(protocol) && !"https".equals(protocol)) {
            throw new MalformedURLException("HTTP 또는 HTTPS 서버 주소만 허용됩니다.");
        }
        return endpoint;
    }

    private static String readResponseBody(
            HttpURLConnection connection,
            int statusCode
    ) throws IOException {
        InputStream stream = statusCode >= 200 && statusCode < 400
                ? connection.getInputStream()
                : connection.getErrorStream();
        if (stream == null) {
            return "";
        }

        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[256];
            int read;
            while ((read = reader.read(buffer)) != -1
                    && body.length() < MAX_RESPONSE_LENGTH) {
                int remaining = MAX_RESPONSE_LENGTH - body.length();
                body.append(buffer, 0, Math.min(read, remaining));
            }
        }
        return body.toString();
    }
}
