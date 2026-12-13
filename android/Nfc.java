package dev.surfacephp.plugins.nfc;

import android.app.Activity;
import dev.surfacephp.app.SurfacePlugin;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;
import android.nfc.NfcAdapter;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.tech.Ndef;
import android.os.Handler;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;

public final class Nfc implements SurfacePlugin {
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
            if (!"read".equals(op) && !"write".equals(op)) throw new IllegalArgumentException("Unknown operation");
            String text = "write".equals(op) ? p.getString("text") : null;
            Handler ui = new Handler(a.getMainLooper());
            adapter.enableReaderMode(a, tag -> ui.post(() -> {
                if (pending != done) return;
                stopReader();
                new Thread(() -> {
                    try (Ndef ndef = Ndef.get(tag)) {
                        if (ndef == null) throw new IllegalArgumentException("Not an NDEF tag");
                        ndef.connect();
                        if (text != null) {
                            NdefMessage message = new NdefMessage(NdefRecord.createTextRecord("en", text));
                            if (!ndef.isWritable() || message.getByteArrayLength() > ndef.getMaxSize())
                                throw new IllegalArgumentException("Tag locked or too small");
                            ndef.writeNdefMessage(message);
                            reply(done, true, null);
                            return;
                        }
                        NdefMessage message = ndef.getNdefMessage();
                        if (message != null) for (NdefRecord r : message.getRecords()) {
                            if (r.getTnf() != NdefRecord.TNF_WELL_KNOWN || !Arrays.equals(r.getType(), NdefRecord.RTD_TEXT)) continue;
                            byte[] bytes = r.getPayload();
                            if (bytes.length == 0 || (bytes[0] & 128) != 0) continue;
                            int offset = 1 + (bytes[0] & 63);
                            if (offset <= bytes.length) {
                                reply(done, new String(bytes, offset, bytes.length - offset, StandardCharsets.UTF_8), null);
                                return;
                            }
                        }
                        reply(done, null, "No UTF-8 text record");
                    } catch (Exception e) {
                        reply(done, null, e.toString());
                    }
                }).start();
            }), NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F
                | NfcAdapter.FLAG_READER_NFC_V, null);
            pending = done;
            disable = () -> adapter.disableReaderMode(a);
            ui.postDelayed(() -> {
                if (pending == done) onHostStopped();
            }, 30000);
        } catch (Exception error) {
            reply(done, null, error.toString());
        }
    }
    private Runnable disable;
    private Consumer<JSONObject> pending;

    private void stopReader() {
        pending = null;
        Runnable stop = disable;
        disable = null;
        if (stop != null) stop.run();
    }

    @Override
    public void onHostStopped() {
        if (pending != null) {
            reply(pending, null, "NFC cancelled or timed out");
            stopReader();
        }
    }
}
