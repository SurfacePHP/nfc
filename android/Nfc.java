package dev.surfacephp.plugins.nfc;

import android.app.Activity;
import android.content.Intent;
import android.provider.Settings;
import dev.surfacephp.app.SurfacePlugin;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONArray;
import android.nfc.NfcAdapter;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.tech.Ndef;
import android.os.Handler;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;

public final class Nfc implements SurfacePlugin {
    private static final int ENABLE = 0x6e21;
    private Consumer<JSONObject> enabling;
    private NfcAdapter requested;

    @Override public void onActivityResult(int code, int result, Intent data) {
        if (code != ENABLE || enabling == null) return;
        Consumer<JSONObject> done = enabling;
        NfcAdapter adapter = requested;
        enabling = null;
        requested = null;
        reply(done, adapter.isEnabled(), null);
    }

    private static void reply(Consumer<JSONObject> done, Object value, String error) {
        try {
            JSONObject response = new JSONObject().put("ok", error == null);
            if (error != null) response.put("error", error);
            else response.put("value", value == null ? JSONObject.NULL : value);
            done.accept(response);
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
    }

    @Override
    public void call(Activity a, String op, JSONObject p, Consumer<JSONObject> done) {
        try {
            NfcAdapter adapter = NfcAdapter.getDefaultAdapter(a);
            if ("requestEnable".equals(op)) {
                if (adapter == null || adapter.isEnabled()) {
                    reply(done, adapter != null, null);
                    return;
                }
                if (enabling != null || pending != null) throw new IllegalStateException("NFC busy");
                try {
                    a.startActivityForResult(new Intent(Settings.Panel.ACTION_NFC), ENABLE);
                } catch (android.content.ActivityNotFoundException missingPanel) {
                    a.startActivityForResult(new Intent(Settings.ACTION_NFC_SETTINGS), ENABLE);
                }
                requested = adapter;
                enabling = done;
                return;
            }
            if ("available".equals(op)) {
                reply(done, adapter != null && adapter.isEnabled(), null);
                return;
            }
            if ("cancel".equals(op)) {
                onHostStopped();
                reply(done, true, null);
                return;
            }
            if (adapter == null || !adapter.isEnabled()) throw new IllegalStateException("NFC disabled or missing");
            if (pending != null) throw new IllegalStateException("Already waiting for a tag");
            boolean inspect = "inspect".equals(op);
            boolean includeId = inspect && p.optBoolean("includeId", false);
            if (!inspect && !"read".equals(op) && !"write".equals(op)) throw new IllegalArgumentException("Unknown operation");
            String text = "write".equals(op) ? p.getString("text") : null;
            Handler ui = new Handler(a.getMainLooper());
            adapter.enableReaderMode(a, tag -> ui.post(() -> {
                if (pending != done || busy) return;
                busy = true;
                new Thread(() -> {
                    try {
                        Object result = transfer(Ndef.get(tag), text, inspect);
                        if (inspect) {
                            JSONArray technologies = new JSONArray();
                            for (String tech : tag.getTechList()) {
                                technologies.put(tech.substring(tech.lastIndexOf('.') + 1));
                            }
                            JSONObject info = (JSONObject) result;
                            info.put("technologies", technologies);
                            if (includeId) {
                                StringBuilder uid = new StringBuilder();
                                for (byte b : tag.getId()) uid.append(String.format("%02X", b & 255));
                                info.put("uid", uid.toString());
                            }
                        }
                        ui.post(() -> finish(done, result, null));
                    } catch (android.nfc.TagLostException lost) {
                        ui.post(() -> finish(done, null, "Tag lost; hold it closer and retry"));
                    } catch (Exception e) {
                        ui.post(() -> finish(done, null, e.toString()));
                    }
                }).start();
            }), NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F
                | NfcAdapter.FLAG_READER_NFC_V, null);
            pending = done;
            disable = () -> adapter.disableReaderMode(a);
            ui.postDelayed(() -> {
                if (pending == done && !busy) finish(done, null, "No tag detected within 30 seconds");
            }, 30000);
        } catch (Exception error) {
            reply(done, null, error.toString());
        }
    }
    private static Object transfer(Ndef ndef, String text, boolean inspect) throws Exception {
        if (ndef == null) {
            if (inspect) return summary("non-ndef", 0, 0);
            throw new IllegalArgumentException("Tag detected without NDEF support");
        }
        try (Ndef connection = ndef) {
            if (text != null) {
                NdefMessage message = encode(text, connection.isWritable(), connection.getMaxSize());
                connection.connect();
                connection.writeNdefMessage(message);
                return true;
            }
            // Reader mode already read NDEF during discovery. Avoid a second radio round trip.
            NdefMessage message = connection.getCachedNdefMessage();
            if (message == null) {
                connection.connect();
                message = connection.getNdefMessage();
            }
            return decode(message, inspect);
        }
    }

    static NdefMessage encode(String text, boolean writable, int capacity) {
        NdefMessage message = new NdefMessage(NdefRecord.createTextRecord("en", text));
        if (!writable || message.getByteArrayLength() > capacity)
            throw new IllegalArgumentException("Tag locked or too small");
        return message;
    }

    static Object decode(NdefMessage message, boolean inspect) throws JSONException {
        NdefRecord[] records = message == null ? new NdefRecord[0] : message.getRecords();
        String kind = records.length == 0 ? "empty" : "other";
        for (NdefRecord r : records) {
            if (r.toUri() != null) kind = "uri";
            if (r.getTnf() != NdefRecord.TNF_WELL_KNOWN || !Arrays.equals(r.getType(), NdefRecord.RTD_TEXT)) continue;
            byte[] bytes = r.getPayload();
            if (bytes.length == 0) continue;
            int offset = 1 + (bytes[0] & 63);
            if (offset > bytes.length) continue;
            if (inspect) return summary("text", records.length, bytes.length - offset);
            return new String(bytes, offset, bytes.length - offset,
                (bytes[0] & 128) == 0 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16);
        }
        if (inspect) return summary(kind, records.length, 0);
        throw new IllegalArgumentException("No NDEF text record (" + kind + ")");
    }

    private static JSONObject summary(String kind, int count, int size) throws JSONException {
        return new JSONObject().put("kind", kind).put("records", count).put("textBytes", size);
    }

    private boolean busy;
    private Runnable disable;
    private Consumer<JSONObject> pending;

    private void finish(Consumer<JSONObject> done, Object result, String error) {
        if (pending != done) return;
        pending = null;
        busy = false;
        Runnable stop = disable;
        disable = null;
        try {
            stop.run();
        } finally {
            reply(done, result, error);
        }
    }

    @Override
    public void onHostStopped() {
        if (pending != null) finish(pending, null, "NFC cancelled");
    }
}
