package main

import (
	"context"
	"crypto/tls"
	"crypto/x509"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"strings"
	"time"

	"github.com/Snawoot/opera-proxy/dialer"
	se "github.com/Snawoot/opera-proxy/seclient"
)

// opera starts a route through Opera's free browser VPN proxies (region EU, AS or AM) instead of WARP, the way the opera-proxy
// tool does: an anonymous SurfEasy sign-up, then the fastest proxy of the region. Returns the dialer every connection goes through.
// ponytail: unofficial API with the browser's built-in keys; Opera can change or block it any day.
func opera(region string) (dialer.ContextDialer, error) {
	base := &net.Dialer{Timeout: 10 * time.Second}
	api, err := se.NewSEClient("se0316", "SILrMEPBmJuhomxWkfm3JalqHX2Eheg1YhlEZiMh8II", &http.Transport{
		DialContext: base.DialContext,
		DialTLSContext: func(ctx context.Context, network, addr string) (net.Conn, error) { // the API answers with a self-signed certificate
			c, err := base.DialContext(ctx, network, addr)
			if err != nil {
				return nil, err
			}
			return tls.Client(c, &tls.Config{InsecureSkipVerify: true}), nil
		},
		ForceAttemptHTTP2: true, TLSHandshakeTimeout: 10 * time.Second,
	})
	if err != nil {
		return nil, err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	if err := api.AnonRegister(ctx); err != nil {
		return nil, fmt.Errorf("opera sign-up: %w", err)
	}
	if err := api.RegisterDevice(ctx); err != nil {
		return nil, fmt.Errorf("opera device: %w", err)
	}
	ips, err := api.Discover(ctx, fmt.Sprintf("\"%s\",,", region))
	if err != nil || len(ips) == 0 {
		return nil, fmt.Errorf("opera servers for %s: %v", region, err)
	}
	roots, err := x509.SystemCertPool() // the proxies themselves have real certificates for <region>0.sec-tunnel.com
	if err != nil {
		return nil, err
	}
	auth := func() (string, error) { return dialer.BasicAuthHeader(api.GetProxyCredentials()), nil }
	var all []dialer.ContextDialer
	for _, ip := range ips {
		all = append(all, dialer.NewProxyDialer(dialer.WrapStringToCb(ip.NetAddr()), dialer.WrapStringToCb(region+"0.sec-tunnel.com"),
			dialer.WrapStringToCb(""), auth, roots, base))
	}
	log(fmt.Sprintf("opera %s: %d servers, picking the fastest", region, len(all)))
	pick := dialer.NewFastestServerSelectionFunc("https://www.cloudflare.com/cdn-cgi/trace", 0, &tls.Config{RootCAs: roots})
	d, err := pick(ctx, all)
	if err != nil {
		return nil, fmt.Errorf("opera: no server answered: %w", err)
	}
	if a, ok := d.(interface{ Address() (string, error) }); ok {
		addr, _ := a.Address()
		log("opera server " + addr)
	}
	// Proxy logins expire: refresh them like the browser does
	go func() {
		for range time.Tick(4 * time.Hour) {
			ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
			if err := api.Login(ctx); err == nil {
				err = api.DeviceGeneratePassword(ctx)
			}
			cancel()
			if err != nil {
				log("opera login refresh: " + err.Error())
			}
		}
	}()
	return d, nil
}

// exitInfo returns the exit's country and Cloudflare colo, for the log; an error when nothing comes back through the route.
func exitInfo(dial func(ctx context.Context, network, addr string) (net.Conn, error)) (string, error) {
	c := &http.Client{Timeout: 10 * time.Second, Transport: &http.Transport{DialContext: dial}}
	resp, err := c.Get("https://www.cloudflare.com/cdn-cgi/trace")
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(resp.Body)
	var colo, loc string
	for _, l := range strings.Split(string(b), "\n") {
		if v, ok := strings.CutPrefix(l, "loc="); ok {
			loc = v
		} else if v, ok := strings.CutPrefix(l, "colo="); ok {
			colo = v
		}
	}
	if loc == "" {
		return "", errors.New("no answer through the route")
	}
	return "exit " + loc + " via " + colo, nil
}
