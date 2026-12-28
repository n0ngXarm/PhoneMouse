//go:build windows

package main

import (
	"strconv"
	"strings"
	"syscall"
	"time"
	"unsafe"
)

var (
	user32        = syscall.NewLazyDLL("user32.dll")
	procSendInput = user32.NewProc("SendInput")
)

const (
	INPUT_MOUSE    = 0
	INPUT_KEYBOARD = 1

	MOUSEEVENTF_MOVE       = 0x0001
	MOUSEEVENTF_LEFTDOWN   = 0x0002
	MOUSEEVENTF_LEFTUP     = 0x0004
	MOUSEEVENTF_RIGHTDOWN  = 0x0008
	MOUSEEVENTF_RIGHTUP    = 0x0010
	MOUSEEVENTF_MIDDLEDOWN = 0x0020
	MOUSEEVENTF_MIDDLEUP   = 0x0040
	MOUSEEVENTF_WHEEL      = 0x0800
	MOUSEEVENTF_HWHEEL     = 0x1000

	KEYEVENTF_EXTENDEDKEY = 0x0001
	KEYEVENTF_KEYUP       = 0x0002

	WHEEL_DELTA = 120
)

type mouseInput struct {
	dx          int32
	dy          int32
	mouseData   uint32
	dwFlags     uint32
	time        uint32
	dwExtraInfo uintptr
}

type keybdInput struct {
	wVk         uint16
	wScan       uint16
	dwFlags     uint32
	time        uint32
	dwExtraInfo uintptr
}

type inputEvent struct {
	typ uint32
	_   uint32 // 64-bit alignment padding before union
	mi  mouseInput
}

type keyInputEvent struct {
	typ uint32
	_   uint32
	ki  keybdInput
	pad [8]byte // match sizeof(INPUT) = 40 on amd64
}

var hidToVK = map[int]uint16{
	// Letters A-Z
	0x04: 0x41, 0x05: 0x42, 0x06: 0x43, 0x07: 0x44, 0x08: 0x45, 0x09: 0x46,
	0x0A: 0x47, 0x0B: 0x48, 0x0C: 0x49, 0x0D: 0x4A, 0x0E: 0x4B, 0x0F: 0x4C,
	0x10: 0x4D, 0x11: 0x4E, 0x12: 0x4F, 0x13: 0x50, 0x14: 0x51, 0x15: 0x52,
	0x16: 0x53, 0x17: 0x54, 0x18: 0x55, 0x19: 0x56, 0x1A: 0x57, 0x1B: 0x58,
	0x1C: 0x59, 0x1D: 0x5A,
	// Numbers 1-0
	0x1E: 0x31, 0x1F: 0x32, 0x20: 0x33, 0x21: 0x34, 0x22: 0x35,
	0x23: 0x36, 0x24: 0x37, 0x25: 0x38, 0x26: 0x39, 0x27: 0x30,
	// Control & Symbols
	0x28: 0x0D, // Enter
	0x29: 0x1B, // Esc
	0x2A: 0x08, // Backspace
	0x2B: 0x09, // Tab
	0x2C: 0x20, // Space
	0x2D: 0xBD, // -
	0x2E: 0xBB, // =
	0x2F: 0xDB, // [
	0x30: 0xDD, // ]
	0x31: 0xDC, // \
	0x33: 0xBA, // ;
	0x34: 0xDE, // '
	0x35: 0xC0, // `
	0x36: 0xBC, // ,
	0x37: 0xBE, // .
	0x38: 0xBF, // /
	0x46: 0x2C, // PrintScreen
	0x4F: 0x27, // Right
	0x50: 0x25, // Left
	0x51: 0x28, // Down
	0x52: 0x26, // Up
}

type WinInjector struct {
	prevMask int
}

func sendMouseRaw(dx, dy int32, data, flags uint32) {
	ev := inputEvent{
		typ: INPUT_MOUSE,
		mi: mouseInput{
			dx:        dx,
			dy:        dy,
			mouseData: data,
			dwFlags:   flags,
		},
	}
	procSendInput.Call(1, uintptr(unsafe.Pointer(&ev)), unsafe.Sizeof(ev))
}

func sendVK(vk uint16, up bool) {
	flags := uint32(0)
	if up {
		flags |= KEYEVENTF_KEYUP
	}
	if vk == 0x25 || vk == 0x26 || vk == 0x27 || vk == 0x28 || vk == 0x5B || vk == 0x2C {
		flags |= KEYEVENTF_EXTENDEDKEY
	}
	ev := keyInputEvent{
		typ: INPUT_KEYBOARD,
		ki: keybdInput{
			wVk:     vk,
			dwFlags: flags,
		},
	}
	procSendInput.Call(1, uintptr(unsafe.Pointer(&ev)), unsafe.Sizeof(ev))
}

func (w *WinInjector) HandleLine(line string) {
	parts := strings.Fields(line)
	if len(parts) == 0 {
		return
	}
	switch parts[0] {
	case "M":
		if len(parts) < 5 {
			return
		}
		dx, _ := strconv.Atoi(parts[1])
		dy, _ := strconv.Atoi(parts[2])
		wh, _ := strconv.Atoi(parts[3])
		pan, _ := strconv.Atoi(parts[4])
		if dx != 0 || dy != 0 {
			sendMouseRaw(int32(dx), int32(dy), 0, MOUSEEVENTF_MOVE)
		}
		if wh != 0 {
			sendMouseRaw(0, 0, uint32(int32(wh*WHEEL_DELTA)), MOUSEEVENTF_WHEEL)
		}
		if pan != 0 {
			sendMouseRaw(0, 0, uint32(int32(pan*WHEEL_DELTA)), MOUSEEVENTF_HWHEEL)
		}

	case "B":
		if len(parts) < 2 {
			return
		}
		mask, _ := strconv.Atoi(parts[1])
		diff := mask ^ w.prevMask
		if diff&1 != 0 {
			if mask&1 != 0 {
				sendMouseRaw(0, 0, 0, MOUSEEVENTF_LEFTDOWN)
			} else {
				sendMouseRaw(0, 0, 0, MOUSEEVENTF_LEFTUP)
			}
		}
		if diff&2 != 0 {
			if mask&2 != 0 {
				sendMouseRaw(0, 0, 0, MOUSEEVENTF_RIGHTDOWN)
			} else {
				sendMouseRaw(0, 0, 0, MOUSEEVENTF_RIGHTUP)
			}
		}
		if diff&4 != 0 {
			if mask&4 != 0 {
				sendMouseRaw(0, 0, 0, MOUSEEVENTF_MIDDLEDOWN)
			} else {
				sendMouseRaw(0, 0, 0, MOUSEEVENTF_MIDDLEUP)
			}
		}
		w.prevMask = mask

	case "K":
		if len(parts) < 3 {
			return
		}
		mod, _ := strconv.Atoi(parts[1])
		hidKey, _ := strconv.Atoi(parts[2])
		var mods []uint16
		if mod&1 != 0 {
			mods = append(mods, 0xA2) // VK_LCONTROL
		}
		if mod&2 != 0 {
			mods = append(mods, 0xA0) // VK_LSHIFT
		}
		if mod&4 != 0 {
			mods = append(mods, 0xA4) // VK_LMENU
		}
		if mod&8 != 0 {
			mods = append(mods, 0x5B) // VK_LWIN
		}
		for _, m := range mods {
			sendVK(m, false)
		}
		if len(mods) > 0 {
			time.Sleep(8 * time.Millisecond)
		}
		if vk, ok := hidToVK[hidKey]; ok {
			sendVK(vk, false)
			time.Sleep(14 * time.Millisecond)
			sendVK(vk, true)
		}
		for i := len(mods) - 1; i >= 0; i-- {
			sendVK(mods[i], true)
		}

	case "C":
		if len(parts) < 2 {
			return
		}
		mask, _ := strconv.Atoi(parts[1])
		var vk uint16
		switch mask {
		case 0x01:
			vk = 0xAF // VK_VOLUME_UP
		case 0x02:
			vk = 0xAE // VK_VOLUME_DOWN
		case 0x04:
			vk = 0xAD // VK_VOLUME_MUTE
		case 0x08:
			vk = 0xB3 // VK_MEDIA_PLAY_PAUSE
		case 0x10:
			vk = 0xB0 // VK_MEDIA_NEXT_TRACK
		case 0x20:
			vk = 0xB1 // VK_MEDIA_PREV_TRACK
		}
		if vk != 0 {
			sendVK(vk, false)
			time.Sleep(15 * time.Millisecond)
			sendVK(vk, true)
		}
	}
}
