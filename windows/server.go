//go:build windows

package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"net"
	"os"
	"os/exec"
	"strings"
	"sync/atomic"
	"syscall"
)

const (
	INPUT_PORT     = 8768
	SCREEN_PORT    = 8767
	DISCOVERY_PORT = 8766
	DISCOVERY_KEY  = "BT_TOUCHPAD_DISCOVER"
)

type ServerState struct {
	ConnectedCount int32
	LastClient     string
	OnChange       func()
}

func getLocalIP() string {
	for _, target := range []string{"192.168.1.1:80", "10.0.0.1:80", "8.8.8.8:80"} {
		conn, err := net.Dial("udp", target)
		if err == nil {
			ip := conn.LocalAddr().(*net.UDPAddr).IP.String()
			conn.Close()
			if ip != "" && !strings.HasPrefix(ip, "127.") {
				return ip
			}
		}
	}
	ifaces, err := net.Interfaces()
	if err == nil {
		for _, iface := range ifaces {
			if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
				continue
			}
			addrs, _ := iface.Addrs()
			for _, a := range addrs {
				if ipnet, ok := a.(*net.IPNet); ok && ipnet.IP.To4() != nil {
					return ipnet.IP.String()
				}
			}
		}
	}
	return "127.0.0.1"
}

func tryAdbReverse() bool {
	cmd := exec.Command("adb", "reverse", fmt.Sprintf("tcp:%d", INPUT_PORT), fmt.Sprintf("tcp:%d", INPUT_PORT))
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	if err := cmd.Run(); err != nil {
		return false
	}
	return true
}

func startInputServer(st *ServerState) {
	ln, err := net.Listen("tcp", fmt.Sprintf("0.0.0.0:%d", INPUT_PORT))
	if err != nil {
		return
	}
	go func() {
		for {
			conn, err := ln.Accept()
			if err != nil {
				continue
			}
			go func(c net.Conn) {
				defer c.Close()
				if tc, ok := c.(*net.TCPConn); ok {
					_ = tc.SetNoDelay(true)
				}
				atomic.AddInt32(&st.ConnectedCount, 1)
				st.LastClient = c.RemoteAddr().String()
				if st.OnChange != nil {
					st.OnChange()
				}
				inj := &WinInjector{}
				sc := bufio.NewScanner(c)
				for sc.Scan() {
					inj.HandleLine(sc.Text())
				}
				atomic.AddInt32(&st.ConnectedCount, -1)
				if st.OnChange != nil {
					st.OnChange()
				}
			}(conn)
		}
	}()
}

func startUdpDiscovery() {
	addr := &net.UDPAddr{IP: net.IPv4zero, Port: DISCOVERY_PORT}
	conn, err := net.ListenUDP("udp", addr)
	if err != nil {
		return
	}
	hostname, _ := os.Hostname()
	if hostname == "" {
		hostname = "Windows-PC"
	}
	go func() {
		buf := make([]byte, 256)
		for {
			n, remote, err := conn.ReadFromUDP(buf)
			if err != nil {
				continue
			}
			if strings.TrimSpace(string(buf[:n])) == DISCOVERY_KEY {
				reply, _ := json.Marshal(map[string]any{
					"name":       hostname,
					"ip":         getLocalIP(),
					"port":       SCREEN_PORT,
					"input_port": INPUT_PORT,
					"os":         "windows",
				})
				_, _ = conn.WriteToUDP(reply, remote)
			}
		}
	}()
}
