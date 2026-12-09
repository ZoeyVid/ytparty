# YT Party relay

Standalone, end‑to‑end‑encrypted server that hosts party state so people on different Minecraft
servers (or none) can listen together. Pure Go, standard library only; shipped as a multi‑arch Docker
image (`zoeyvid/ytparty`, `ghcr.io/zoeyvid/ytparty`).

## Run

Use the shipped `compose.yaml` from the relay folder: set `YTPARTY_RELAY_PRIVATE_KEY` in its
`environment:` section, then start it with:

```
docker compose up -d
```

It listens on **25599/tcp** by default (`image: zoeyvid/ytparty`, or `ghcr.io/zoeyvid/ytparty`). Clients enter the host, port and, as the password, the key the relay logs at every start in the
in‑game *Relay* screen.

## Configuration

`YTPARTY_RELAY_PRIVATE_KEY` (required, base64url P‑521 private key followed by an ML‑DSA‑87 seed), `YTPARTY_RELAY_HOST` (default `0.0.0.0`),
`YTPARTY_RELAY_PORT` (default `25599`). See [`../docs/CONFIGURATION.md`](../docs/CONFIGURATION.md).

## Security

Static‑key hybrid (P‑521 ＋ ML‑KEM‑1024 ＋ ML‑DSA‑87, Noise NK‑style) forward‑secret handshake, padded AES‑256‑GCM traffic,
per‑IP rate limiting. See [`../docs/SECURITY.md`](../docs/SECURITY.md).
