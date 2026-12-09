package main

import (
	"context"
	"crypto/ecdh"
	"crypto/mldsa"
	"crypto/rand"
	"crypto/sha512"
	"encoding/base64"
	"log"
	"log/slog"
	"net"
	"os"
	"os/signal"
	"slices"
	"sync"
	"syscall"
	"time"
)

func env(k, def string) string {
	if v := os.Getenv(k); v != "" {
		return v
	}
	return def
}

func main() {
	var priv *ecdh.PrivateKey
	var sig *mldsa.PrivateKey
	seed, err := base64.RawURLEncoding.DecodeString(os.Getenv("YTPARTY_RELAY_PRIVATE_KEY"))
	if err == nil {
		priv, err = ecdh.P521().NewPrivateKey(seed[:min(66, len(seed))])
	}
	if err == nil {
		sig, err = mldsa.NewPrivateKey(mldsa.MLDSA87(), seed[66:])
	}
	if err != nil {
		example, err := ecdh.P521().GenerateKey(rand.Reader)
		if err != nil {
			log.Fatal(err)
		}
		exampleSeed := make([]byte, mldsa.PrivateKeySize)
		rand.Read(exampleSeed)
		log.Print("FATAL: YTPARTY_RELAY_PRIVATE_KEY is required and must be a base64url P-521 private key followed by an ML-DSA-87 seed.")
		log.Printf("       for example: YTPARTY_RELAY_PRIVATE_KEY=%s", base64.RawURLEncoding.EncodeToString(slices.Concat(example.Bytes(), exampleSeed)))
		log.Fatal("       set YTPARTY_RELAY_PRIVATE_KEY and start again")
	}
	id := slices.Concat(priv.PublicKey().Bytes(), sig.PublicKey().Bytes())
	key := sha512.Sum384(id)
	host := env("YTPARTY_RELAY_HOST", "0.0.0.0")
	port := env("YTPARTY_RELAY_PORT", "25599")
	r := &relay{
		priv:          priv,
		sig:           sig,
		id:            id,
		key:           key[:],
		byID:          map[string]*party{},
		playerToParty: map[string]string{},
		conns:         map[string]*conn{},
		tokens:        map[string]tokenInfo{},
		perIP:         map[string]*ipState{},
	}
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()
	ln, err := net.Listen("tcp", net.JoinHostPort(host, port))
	if err != nil {
		log.Fatal(err)
	}
	slog.Info("listening", "host", host, "port", port)
	slog.Info("key for clients", "key", base64.RawURLEncoding.EncodeToString(r.key))
	go r.sweepTokens(ctx)
	go func() { <-ctx.Done(); ln.Close() }()
	var wg sync.WaitGroup
	for {
		c, err := ln.Accept()
		if err != nil {
			if ctx.Err() != nil {
				break
			}
			continue
		}
		if tc, ok := c.(*net.TCPConn); ok {
			tc.SetKeepAlive(true)
			tc.SetKeepAlivePeriod(30 * time.Second)
		}
		wg.Go(func() { r.handle(c) })
	}
	r.mu.Lock()
	for _, cc := range r.conns {
		cc.stop()
	}
	r.mu.Unlock()
	wg.Wait()
	slog.Info("shutdown")
}
