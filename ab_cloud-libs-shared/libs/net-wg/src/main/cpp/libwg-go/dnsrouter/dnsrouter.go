// SPDX-License-Identifier: Apache-2.0

// Package dnsrouter #2516 forces every plain DNS lookup inside the tunnel to the fleet's one local
// resolver (netwg.LocalDnsRouter, a loopback socket of this process). UDP :53 to anything but the
// fleet's own resolvers is taken off the tun, asked there and answered as if the addressed server
// had replied; TCP :53 (IPv4) is redirected to the first fleet resolver.
package dnsrouter

import (
	"encoding/binary"
	"net"
	"net/netip"
	"strings"
	"sync"

	"golang.zx2c4.com/wireguard/tun"
)

const (
	protoTCP = 6
	protoUDP = 17
	headroom = 16 // room the Linux tun needs before the packet (virtio header)
)

type Device struct {
	tun.Device
	direct   map[netip.Addr]bool // the fleet resolvers: their packets pass untouched
	redirect netip.Addr          // where TCP :53 goes; invalid = leave TCP alone
	conn     net.Conn
	nat      sync.Map // client addr:port -> the server address it dialled
}

// Wrap returns dev with DNS routed to the resolver at 127.0.0.1:port. direct is a comma list of fleet resolvers.
func Wrap(dev tun.Device, port int, direct string) (*Device, error) {
	conn, err := net.DialUDP("udp4", nil, &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1), Port: port})
	if err != nil {
		return nil, err
	}
	d := &Device{Device: dev, conn: conn, direct: map[netip.Addr]bool{}}
	for _, s := range strings.Split(direct, ",") {
		if a, err := netip.ParseAddr(strings.TrimSpace(s)); err == nil {
			d.direct[a] = true
			if !d.redirect.IsValid() && a.Is4() {
				d.redirect = a
			}
		}
	}
	go d.replies()
	return d, nil
}

func (d *Device) Close() error {
	d.conn.Close()
	return d.Device.Close()
}

func (d *Device) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	for {
		n, err := d.Device.Read(bufs, sizes, offset)
		kept := 0
		for i := 0; i < n; i++ {
			p := bufs[i][offset : offset+sizes[i]]
			if d.take(p) {
				continue
			}
			if kept != i {
				copy(bufs[kept][offset:], p)
				sizes[kept] = sizes[i]
			}
			kept++
		}
		if kept > 0 || err != nil || n == 0 {
			return kept, err
		}
	}
}

func (d *Device) Write(bufs [][]byte, offset int) (int, error) {
	for _, b := range bufs {
		d.unNat(b[offset:])
	}
	return d.Device.Write(bufs, offset)
}

type packet struct {
	proto    byte
	src, dst netip.AddrPort
	l4       []byte
}

// parse reads an IPv4/IPv6 packet carrying TCP or UDP with no extension headers and no fragmentation.
func parse(p []byte) (packet, bool) {
	var q packet
	var src, dst netip.Addr
	switch {
	case len(p) >= 20 && p[0]>>4 == 4:
		ihl := int(p[0]&0x0f) * 4
		total := int(binary.BigEndian.Uint16(p[2:]))
		if ihl < 20 || total > len(p) || total < ihl || binary.BigEndian.Uint16(p[6:])&0x3fff != 0 {
			return q, false
		}
		q.proto, q.l4 = p[9], p[ihl:total]
		src, dst = netip.AddrFrom4([4]byte(p[12:16])), netip.AddrFrom4([4]byte(p[16:20]))
	case len(p) >= 40 && p[0]>>4 == 6:
		total := 40 + int(binary.BigEndian.Uint16(p[4:]))
		if total > len(p) {
			return q, false
		}
		q.proto, q.l4 = p[6], p[40:total]
		src, dst = netip.AddrFrom16([16]byte(p[8:24])), netip.AddrFrom16([16]byte(p[24:40]))
	default:
		return q, false
	}
	min := map[byte]int{protoUDP: 8, protoTCP: 20}[q.proto]
	if min == 0 || len(q.l4) < min {
		return q, false
	}
	q.src = netip.AddrPortFrom(src, binary.BigEndian.Uint16(q.l4))
	q.dst = netip.AddrPortFrom(dst, binary.BigEndian.Uint16(q.l4[2:]))
	return q, true
}

// take handles an outgoing packet; true = it must not reach the tunnel.
func (d *Device) take(p []byte) bool {
	q, ok := parse(p)
	if !ok || q.dst.Port() != 53 || d.direct[q.dst.Addr()] {
		return false
	}
	if q.proto == protoTCP {
		if q.dst.Addr().Is4() && d.redirect.IsValid() {
			d.nat.Store(q.src, q.dst.Addr())
			rewrite(p, 16, 16, d.redirect)
		}
		return false
	}
	// header the resolver echoes back: family, client, server, then the DNS message
	m := []byte{4}
	if q.src.Addr().Is6() {
		m[0] = 6
	}
	for _, a := range []netip.AddrPort{q.src, q.dst} {
		m = append(m, a.Addr().AsSlice()...)
		m = binary.BigEndian.AppendUint16(m, a.Port())
	}
	d.conn.Write(append(m, q.l4[8:]...))
	return true
}

// unNat restores the address the client dialled on a redirected TCP reply.
func (d *Device) unNat(p []byte) {
	q, ok := parse(p)
	if !ok || q.proto != protoTCP || q.src.Port() != 53 || q.src.Addr() != d.redirect {
		return
	}
	if orig, ok := d.nat.Load(q.dst); ok {
		rewrite(p, 12, 16, orig.(netip.Addr))
	}
}

// rewrite replaces an IPv4 address at field in a TCP packet and recomputes both checksums.
func rewrite(p []byte, field, tcpSum int, to netip.Addr) {
	ihl := int(p[0]&0x0f) * 4
	a := to.As4()
	copy(p[field:field+4], a[:])
	p[10], p[11] = 0, 0
	binary.BigEndian.PutUint16(p[10:], checksum(0, p[:ihl]))
	l4 := p[ihl:binary.BigEndian.Uint16(p[2:])]
	l4[tcpSum], l4[tcpSum+1] = 0, 0
	binary.BigEndian.PutUint16(l4[tcpSum:], checksum(pseudo(p[12:20], protoTCP, len(l4)), l4))
}

func pseudo(addrs []byte, proto byte, length int) uint32 {
	return sum(uint32(proto)+uint32(length), addrs)
}

func sum(s uint32, b []byte) uint32 {
	for ; len(b) >= 2; b = b[2:] {
		s += uint32(binary.BigEndian.Uint16(b))
	}
	if len(b) == 1 {
		s += uint32(b[0]) << 8
	}
	return s
}

func checksum(initial uint32, b []byte) uint16 {
	s := sum(initial, b)
	for s > 0xffff {
		s = s>>16 + s&0xffff
	}
	return ^uint16(s)
}

// reply turns the resolver's echo (header + answer) into the UDP packet the client expects.
func reply(m []byte) []byte {
	if len(m) < 1 {
		return nil
	}
	n := 4
	if m[0] == 6 {
		n = 16
	}
	if len(m) < 1+2*(n+2) {
		return nil
	}
	cli, cliPort := m[1:1+n], m[1+n:3+n]
	srv, srvPort := m[3+n:3+2*n], m[3+2*n:5+2*n]
	dns := m[5+2*n:]
	ipLen := 20
	if n == 16 {
		ipLen = 40
	}
	p := make([]byte, ipLen+8+len(dns))
	udp := p[ipLen:]
	copy(udp, srvPort)
	copy(udp[2:], cliPort)
	binary.BigEndian.PutUint16(udp[4:], uint16(len(udp)))
	copy(udp[8:], dns)
	var addrs []byte
	if n == 4 {
		p[0], p[8], p[9] = 0x45, 64, protoUDP
		binary.BigEndian.PutUint16(p[2:], uint16(len(p)))
		copy(p[12:], srv)
		copy(p[16:], cli)
		binary.BigEndian.PutUint16(p[10:], checksum(0, p[:20]))
		addrs = p[12:20]
	} else {
		p[0], p[6], p[7] = 0x60, protoUDP, 64
		binary.BigEndian.PutUint16(p[4:], uint16(len(udp)))
		copy(p[8:], srv)
		copy(p[24:], cli)
		addrs = p[8:40]
	}
	c := checksum(pseudo(addrs, protoUDP, len(udp)), udp)
	if c == 0 {
		c = 0xffff
	}
	binary.BigEndian.PutUint16(udp[6:], c)
	return p
}

func (d *Device) replies() {
	m := make([]byte, 65535)
	for {
		n, err := d.conn.Read(m)
		if err != nil {
			return
		}
		if p := reply(m[:n]); p != nil {
			d.Device.Write([][]byte{append(make([]byte, headroom), p...)}, headroom)
		}
	}
}
