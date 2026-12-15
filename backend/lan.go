//go:build standalone

package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"encoding/pem"
	"errors"
	"fmt"
	"math/big"
	"net"
	"os"
	"path/filepath"
	"time"
)

func privateAddress(choice string) (string, error) {
	addresses, err := net.InterfaceAddrs()
	if err != nil {
		return "", err
	}
	for _, address := range addresses {
		network, ok := address.(*net.IPNet)
		if !ok {
			continue
		}
		ip := network.IP.To4()
		if ip != nil && ip.IsPrivate() && (choice == "auto" || choice == ip.String()) {
			return ip.String(), nil
		}
	}
	return "", fmt.Errorf("choose an assigned private IPv4 address with --lan=IP")
}

func certificate(dir, ip string) (string, string, error) {
	path := filepath.Join(dir, "tls-"+ip+".pem")
	pair, err := tls.LoadX509KeyPair(path, path)
	if err == nil {
		leaf, err := x509.ParseCertificate(pair.Certificate[0])
		if err != nil {
			return "", "", err
		}
		if leaf.VerifyHostname(ip) == nil && time.Now().Add(24*time.Hour).Before(leaf.NotAfter) {
			return path, fmt.Sprintf("%X", sha256.Sum256(leaf.Raw)), nil
		}
	} else if !errors.Is(err, os.ErrNotExist) {
		return "", "", err
	}
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return "", "", err
	}
	now := time.Now()
	serial, err := rand.Int(rand.Reader, new(big.Int).Lsh(big.NewInt(1), 128))
	if err != nil {
		return "", "", err
	}
	template := &x509.Certificate{
		SerialNumber: serial,
		IPAddresses:  []net.IP{net.ParseIP(ip)},
		NotBefore:    now.Add(-5 * time.Minute), NotAfter: now.AddDate(1, 0, 0),
		KeyUsage: x509.KeyUsageDigitalSignature, ExtKeyUsage: []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
	}
	der, err := x509.CreateCertificate(rand.Reader, template, template, &key.PublicKey, key)
	if err != nil {
		return "", "", err
	}
	private, err := x509.MarshalECPrivateKey(key)
	if err != nil {
		return "", "", err
	}
	bundle := pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der})
	bundle = append(bundle, pem.EncodeToMemory(&pem.Block{Type: "EC PRIVATE KEY", Bytes: private})...)
	tmp, err := os.CreateTemp(dir, "cert-")
	if err != nil {
		return "", "", err
	}
	defer os.Remove(tmp.Name())
	_, writeErr := tmp.Write(bundle)
	closeErr := tmp.Close()
	if writeErr != nil {
		return "", "", writeErr
	}
	if closeErr != nil {
		return "", "", closeErr
	}
	if err := os.Rename(tmp.Name(), path); err != nil {
		return "", "", err
	}
	return path, fmt.Sprintf("%X", sha256.Sum256(der)), nil
}
