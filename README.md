# surfacephp/nfc

Foreground NFC text reader and writer. read returns the first UTF-8 or UTF-16 NDEF text record. write replaces the entire NDEF message on the next writable formatted tag. Tap within 30 seconds. cancel stops waiting.

Android 13+ · MIT. Install from a private Composer repository and rebuild the app.
Each call returns a `Surface\NativeRequest`; handle errors and cancellation.

```php
use Surface\Nfc\Nfc;
```

- `Nfc::available()`
- `Nfc::inspect()` returns `kind` (`non-ndef`, `empty`, `text`, `uri` or `other`), `records` and `textBytes` without returning tag IDs or content.
- `Nfc::read()`
- `Nfc::write(string $text)`
- `Nfc::cancel()`
