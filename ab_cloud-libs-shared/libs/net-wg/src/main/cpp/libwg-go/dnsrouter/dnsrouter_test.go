// SPDX-License-Identifier: Apache-2.0
package dnsrouter

import (
	"bytes"
	"encoding/binary"
	"net"
	"net/netip"
	"os"
	"testing"
	"time"

	"golang.zx2c4.com/wireguard/tun"
)

type fake struct {
	tun.Device
	out [][]byte
	in  chan []byte
}

func (f *fake) Read(b [][]byte, s []int, off int) (int, error) {
	if len(f.out) == 0 {
		return 0, os.ErrClosed
	}
	s[0] = copy(b[0][off:], f.out[0])
	f.out = f.out[1:]
	return 1, nil
}
func (f *fake) Write(b [][]byte, off int) (int, error) {
	f.in <- append([]byte(nil), b[0][off:]...)
	return 1, nil
}
func (f *fake) Close() error { return nil }

func udp(src, dst string, payload []byte) []byte {
	s, d := netip.MustParseAddrPort(src), netip.MustParseAddrPort(dst)
	m := []byte{4}
	if s.Addr().Is6() {
		m[0] = 6
	}
	for _, a := range []netip.AddrPort{d, s} { // reply() swaps: it builds server -> client
		m = append(m, a.Addr().AsSlice()...)
		m = binary.BigEndian.AppendUint16(m, a.Port())
	}
	return reply(append(m, payload...))
}

func tcp(src, dst string) []byte {
	s, d := netip.MustParseAddrPort(src), netip.MustParseAddrPort(dst)
	p := make([]byte, 40)
	p[0], p[8], p[9] = 0x45, 64, protoTCP
	binary.BigEndian.PutUint16(p[2:], 40)
	copy(p[12:], s.Addr().AsSlice())
	copy(p[16:], d.Addr().AsSlice())
	binary.BigEndian.PutUint16(p[20:], s.Port())
	binary.BigEndian.PutUint16(p[22:], d.Port())
	return p
}

// An app with its own resolver is forced to the router; the fleet resolvers and other traffic pass.
func TestEveryForeignLookupIsAnsweredByTheRouter(t *testing.T) {
	srv, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatal(err)
	}
	defer srv.Close()
	go func() {
		b := make([]byte, 2000)
		for {
			n, from, err := srv.ReadFromUDP(b)
			if err != nil {
				return
			}
			srv.WriteToUDP(bytes.Replace(b[:n], []byte("ask"), []byte("ans"), 1), from)
		}
	}()
	for _, server := range []string{"192.0.2.53:53", "10.255.255.53:53", "[2001:db8::1]:53"} {
		client := "10.0.0.9:4000"
		if server[0] == '[' {
			client = "[fd00::9]:4000"
		}
		f := &fake{in: make(chan []byte, 1), out: [][]byte{udp(client, server, []byte("ask"))}}
		d, err := Wrap(f, srv.LocalAddr().(*net.UDPAddr).Port, "10.0.0.1,10.0.0.4")
		if err != nil {
			t.Fatal(err)
		}
		if n, _ := d.Read([][]byte{make([]byte, 2000)}, []int{0}, 16); n != 0 {
			t.Fatalf("%s reached the tunnel", server)
		}
		select {
		case p := <-f.in:
			if !bytes.Equal(p, udp(server, client, []byte("ans"))) {
				t.Fatalf("%s: wrong reply %x", server, p)
			}
		case <-time.After(2 * time.Second):
			t.Fatalf("%s: no reply", server)
		}
		d.Close()
	}
	for _, pass := range [][]byte{udp("10.0.0.9:4000", "10.0.0.4:53", []byte("x")), udp("10.0.0.9:4000", "192.0.2.53:443", []byte("x"))} {
		d := &Device{Device: &fake{}, direct: map[netip.Addr]bool{netip.MustParseAddr("10.0.0.4"): true}}
		if d.take(pass) {
			t.Fatalf("taken: %x", pass)
		}
	}
}

func TestTcpIsRedirectedAndRestored(t *testing.T) {
	d := &Device{redirect: netip.MustParseAddr("10.0.0.1"), direct: map[netip.Addr]bool{}}
	out := tcp("10.0.0.9:4000", "192.0.2.53:53")
	if d.take(out) {
		t.Fatal("TCP must go on, redirected")
	}
	if q, _ := parse(out); q.dst.Addr() != d.redirect {
		t.Fatal("not redirected", q.dst)
	}
	if checksum(0, out[:20]) != 0 || checksum(pseudo(out[12:20], protoTCP, 20), out[20:]) != 0 {
		t.Fatal("bad checksum")
	}
	back := tcp("10.0.0.1:53", "10.0.0.9:4000")
	d.unNat(back)
	if q, _ := parse(back); q.src.Addr() != netip.MustParseAddr("192.0.2.53") {
		t.Fatal("reply not restored", q.src)
	}
}
