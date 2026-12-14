<p align="center">
  <a href="https://github.com/SurfacePHP/surface"><img src="docs/banner.svg" alt="SurfacePHP NFC" width="100%"></a>
</p>

<p align="center"><strong>Inspect a nearby tag or read and replace NDEF text.</strong></p>

<p align="center">
  <a href="https://packagist.org/packages/surfacephp/nfc"><img alt="Packagist downloads" src="https://img.shields.io/packagist/dt/surfacephp/nfc?style=flat-square&amp;logo=packagist"></a>
</p>

<p align="center">
  <a href="#installation">Installation</a> ·
  <a href="#usage">Usage</a> ·
  <a href="src/Nfc.php">PHP API</a> ·
  <a href="https://github.com/SurfacePHP/surface/blob/main/docs/plugins.md">Plugin guide</a> ·
  <a href="LICENSE">MIT</a> ·
  <a href="#sponsors">Sponsors</a>
</p>

## Installation

```sh
composer require surfacephp/nfc
```

Rebuild your Android app (API 33+).

The iOS development backend requires an NFC-capable iPhone and the NDEF
reader entitlement in the provisioning profile and signed application.
`inspect(includeId: true)` is unavailable in NDEF sessions.

## Usage

Start a foreground scan, then present a tag within 30 seconds:

```php
use Surface\Nfc\Nfc;

Nfc::inspect()->then(function (array $tag): void {
    echo $tag['kind'];
});
```

<details>
<summary>API notes and limitations</summary>

Foreground NFC text reader and writer. read returns the first UTF-8 or UTF-16 NDEF text record. write replaces the entire NDEF message on the next writable formatted tag. Tap within 30 seconds. cancel stops waiting.

- `Nfc::available()`
- `Nfc::inspect()` returns `technologies`, `kind` (`non-ndef`, `empty`, `text`, `uri` or `other`), `records` and `textBytes` without returning tag IDs or content. `inspect(includeId: true)` also returns the hexadecimal `uid`, which can be empty or randomized.
- `Nfc::read()`
- `Nfc::write(string $text)`
- `Nfc::cancel()`

</details>

## Sponsors

**Fully funded by [Layeron](https://layeron.dev).** · [Open Collective](https://opencollective.com/surfacephp) · [Become a sponsor](https://github.com/SurfacePHP/surface#sponsors)
