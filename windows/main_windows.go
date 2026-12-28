//go:build windows

package main

import (
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"sync/atomic"
	"syscall"
	"unsafe"
)

var (
	kernel32               = syscall.NewLazyDLL("kernel32.dll")
	gdi32                  = syscall.NewLazyDLL("gdi32.dll")
	procGetModuleHandleW   = kernel32.NewProc("GetModuleHandleW")
	procRegisterClassExW   = user32.NewProc("RegisterClassExW")
	procCreateWindowExW    = user32.NewProc("CreateWindowExW")
	procShowWindow         = user32.NewProc("ShowWindow")
	procUpdateWindow       = user32.NewProc("UpdateWindow")
	procGetMessageW        = user32.NewProc("GetMessageW")
	procTranslateMessage   = user32.NewProc("TranslateMessage")
	procDispatchMessageW   = user32.NewProc("DispatchMessageW")
	procDefWindowProcW     = user32.NewProc("DefWindowProcW")
	procPostQuitMessage    = user32.NewProc("PostQuitMessage")
	procDestroyWindow      = user32.NewProc("DestroyWindow")
	procLoadIconW          = user32.NewProc("LoadIconW")
	procLoadCursorW        = user32.NewProc("LoadCursorW")
	procSetWindowTextW     = user32.NewProc("SetWindowTextW")
	procSendMessageW       = user32.NewProc("SendMessageW")
	procMessageBoxW        = user32.NewProc("MessageBoxW")
	procPostMessageW       = user32.NewProc("PostMessageW")
	procCreateFontW        = gdi32.NewProc("CreateFontW")
	procCreateSolidBrush   = gdi32.NewProc("CreateSolidBrush")
	procSetTextColor       = gdi32.NewProc("SetTextColor")
	procSetBkMode          = gdi32.NewProc("SetBkMode")
)

const (
	WS_OVERLAPPED  = 0x00000000
	WS_CAPTION     = 0x00C00000
	WS_SYSMENU     = 0x00080000
	WS_MINIMIZEBOX = 0x00020000
	WS_VISIBLE     = 0x10000000
	WS_CHILD       = 0x40000000
	BS_PUSHBUTTON  = 0x00000000

	WM_DESTROY       = 0x0002
	WM_COMMAND       = 0x0111
	WM_SETFONT       = 0x0030
	WM_CTLCOLORSTATIC = 0x0138
	WM_APP_REFRESH   = 0x8001

	SW_SHOW        = 5
	IDC_ARROW      = 32512
	TRANSPARENT    = 1
	MB_OK          = 0x00000000
	MB_ICONINFO    = 0x00000040
	MB_ICONWARNING = 0x00000030

	ID_BTN_INSTALL  = 1001
	ID_BTN_AUTOSTART = 1002
	ID_BTN_FIREWALL = 1003
	ID_BTN_USB      = 1004
	ID_BTN_QUIT     = 1005
)

type wndClassExW struct {
	cbSize        uint32
	style         uint32
	lpfnWndProc   uintptr
	cbClsExtra    int32
	cbWndExtra    int32
	hInstance     uintptr
	hIcon         uintptr
	hCursor       uintptr
	hbrBackground uintptr
	lpszMenuName  *uint16
	lpszClassName *uint16
	hIconSm       uintptr
}

type point struct{ x, y int32 }

type msg struct {
	hwnd    uintptr
	message uint32
	wParam  uintptr
	lParam  uintptr
	time    uint32
	pt      point
}

var (
	mainHwnd    uintptr
	statusHwnd  uintptr
	infoHwnd    uintptr
	bgBrush     uintptr
	serverState = &ServerState{}
)

func utf16Ptr(s string) *uint16 {
	p, _ := syscall.UTF16PtrFromString(s)
	return p
}

func makeFont(height int32, bold bool) uintptr {
	weight := int32(400)
	if bold {
		weight = 700
	}
	f, _, _ := procCreateFontW.Call(
		uintptr(height), 0, 0, 0, uintptr(weight),
		0, 0, 0, 1, 0, 0, 5, 0,
		uintptr(unsafe.Pointer(utf16Ptr("Segoe UI"))),
	)
	return f
}

func createChild(className, text string, style uint32, x, y, w, h int32, parent, id, hInst, font uintptr) uintptr {
	hwnd, _, _ := procCreateWindowExW.Call(
		0,
		uintptr(unsafe.Pointer(utf16Ptr(className))),
		uintptr(unsafe.Pointer(utf16Ptr(text))),
		uintptr(WS_CHILD|WS_VISIBLE|style),
		uintptr(x), uintptr(y), uintptr(w), uintptr(h),
		parent, id, hInst, 0,
	)
	if font != 0 {
		procSendMessageW.Call(hwnd, WM_SETFONT, font, 1)
	}
	return hwnd
}

func refreshStatusUI() {
	if statusHwnd == 0 {
		return
	}
	n := atomic.LoadInt32(&serverState.ConnectedCount)
	if n > 0 {
		txt := fmt.Sprintf("● Connected (%d phone) — %s", n, serverState.LastClient)
		procSetWindowTextW.Call(statusHwnd, uintptr(unsafe.Pointer(utf16Ptr(txt))))
	} else {
		txt := fmt.Sprintf("● Ready — Waiting for BT Touchpad phone (LAN: %s:%d)", getLocalIP(), INPUT_PORT)
		procSetWindowTextW.Call(statusHwnd, uintptr(unsafe.Pointer(utf16Ptr(txt))))
	}
}

func showMsg(title, body string, flags uint32) {
	procMessageBoxW.Call(
		mainHwnd,
		uintptr(unsafe.Pointer(utf16Ptr(body))),
		uintptr(unsafe.Pointer(utf16Ptr(title))),
		uintptr(MB_OK|flags),
	)
}

func installToPC() {
	exe, err := os.Executable()
	if err != nil {
		showMsg("Install Failed", err.Error(), MB_ICONWARNING)
		return
	}
	appDir := filepath.Join(os.Getenv("LOCALAPPDATA"), "BTTouchpad")
	if err := os.MkdirAll(appDir, 0755); err != nil {
		showMsg("Install Failed", err.Error(), MB_ICONWARNING)
		return
	}
	dst := filepath.Join(appDir, "BT-Touchpad.exe")
	if !stringsEqualFold(exe, dst) {
		if err := copyFile(exe, dst); err != nil {
			showMsg("Install Failed", "Could not copy EXE: "+err.Error(), MB_ICONWARNING)
			return
		}
	}

	// Create Desktop & Start Menu shortcuts via PowerShell (built into every Windows 10/11)
	ps := fmt.Sprintf(
		`$s=(New-Object -ComObject WScript.Shell);`+
			`$d=$s.CreateShortcut([Environment]::GetFolderPath('Desktop')+'\BT Touchpad.lnk');`+
			`$d.TargetPath='%s';$d.IconLocation='%s,0';$d.Save();`+
			`$m=$s.CreateShortcut($env:APPDATA+'\Microsoft\Windows\Start Menu\Programs\BT Touchpad.lnk');`+
			`$m.TargetPath='%s';$m.IconLocation='%s,0';$m.Save()`,
		dst, dst, dst, dst,
	)
	cmd := exec.Command("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps)
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	_ = cmd.Run()

	showMsg("Installed!",
		"BT Touchpad has been installed to:\n"+dst+"\n\nDesktop & Start Menu shortcuts created!",
		MB_ICONINFO)
}

func enableAutoStart() {
	exe, err := os.Executable()
	if err != nil {
		return
	}
	appDst := filepath.Join(os.Getenv("LOCALAPPDATA"), "BTTouchpad", "BT-Touchpad.exe")
	if _, err := os.Stat(appDst); err == nil {
		exe = appDst
	}
	cmd := exec.Command("reg", "add",
		`HKCU\Software\Microsoft\Windows\CurrentVersion\Run`,
		"/v", "BTTouchpad", "/t", "REG_SZ", "/d", fmt.Sprintf(`"%s"`, exe), "/f")
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	if err := cmd.Run(); err != nil {
		showMsg("Auto-Start", "Failed to add startup entry: "+err.Error(), MB_ICONWARNING)
		return
	}
	showMsg("Auto-Start Enabled", "BT Touchpad will now start automatically when Windows logs in!", MB_ICONINFO)
}

func openFirewallPorts() {
	ps := `Start-Process netsh -Verb RunAs -ArgumentList 'advfirewall firewall add rule name="BT Touchpad Input" dir=in action=allow protocol=TCP localport=8768';` +
		`Start-Process netsh -Verb RunAs -ArgumentList 'advfirewall firewall add rule name="BT Touchpad Discovery" dir=in action=allow protocol=UDP localport=8766'`
	cmd := exec.Command("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps)
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	_ = cmd.Start()
	showMsg("Windows Firewall", "Approve the Administrator prompt to allow ports 8768 (TCP) & 8766 (UDP) on LAN.", MB_ICONINFO)
}

func copyFile(src, dst string) error {
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()
	out, err := os.Create(dst)
	if err != nil {
		return err
	}
	defer out.Close()
	_, err = io.Copy(out, in)
	return err
}

func stringsEqualFold(a, b string) bool {
	return filepath.Clean(a) == filepath.Clean(b)
}

func wndProc(hwnd uintptr, umsg uint32, wParam, lParam uintptr) uintptr {
	switch umsg {
	case WM_CTLCOLORSTATIC:
		procSetTextColor.Call(wParam, 0x00F0E8E2) // light slate BGR
		procSetBkMode.Call(wParam, TRANSPARENT)
		return bgBrush

	case WM_APP_REFRESH:
		refreshStatusUI()
		return 0

	case WM_COMMAND:
		switch uint16(wParam & 0xFFFF) {
		case ID_BTN_INSTALL:
			go installToPC()
		case ID_BTN_AUTOSTART:
			go enableAutoStart()
		case ID_BTN_FIREWALL:
			go openFirewallPorts()
		case ID_BTN_USB:
			go func() {
				if tryAdbReverse() {
					showMsg("USB Cable Ready", "ADB reverse active (127.0.0.1:8768)!\nTap status pill -> USB/LAN on phone.", MB_ICONINFO)
				} else {
					showMsg("USB Not Detected", "Connect Android phone with USB Debugging enabled (and adb.exe in PATH), or use Offline LAN Wi-Fi.", MB_ICONWARNING)
				}
			}()
		case ID_BTN_QUIT:
			procDestroyWindow.Call(hwnd)
		}
		return 0

	case WM_DESTROY:
		procPostQuitMessage.Call(0)
		return 0
	}
	ret, _, _ := procDefWindowProcW.Call(hwnd, uintptr(umsg), wParam, lParam)
	return ret
}

func main() {
	runtime.LockOSThread()

	serverState.OnChange = func() {
		if mainHwnd != 0 {
			procPostMessageW.Call(mainHwnd, WM_APP_REFRESH, 0, 0)
		}
	}
	startInputServer(serverState)
	startUdpDiscovery()
	go tryAdbReverse()

	hInst, _, _ := procGetModuleHandleW.Call(0)
	hIcon, _, _ := procLoadIconW.Call(hInst, uintptr(1))
	hCursor, _, _ := procLoadCursorW.Call(0, uintptr(IDC_ARROW))
	bgBrush, _, _ = procCreateSolidBrush.Call(0x001A110D) // Deep OLED navy #0D111A (BGR)

	clsName := utf16Ptr("BTTouchpadWinClass")
	wc := wndClassExW{
		cbSize:        uint32(unsafe.Sizeof(wndClassExW{})),
		lpfnWndProc:   syscall.NewCallback(wndProc),
		hInstance:     hInst,
		hIcon:         hIcon,
		hCursor:       hCursor,
		hbrBackground: bgBrush,
		lpszClassName: clsName,
		hIconSm:       hIcon,
	}
	procRegisterClassExW.Call(uintptr(unsafe.Pointer(&wc)))

	style := uint32(WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX)
	mainHwnd, _, _ = procCreateWindowExW.Call(
		0,
		uintptr(unsafe.Pointer(clsName)),
		uintptr(unsafe.Pointer(utf16Ptr("BT Touchpad — Windows Companion"))),
		uintptr(style),
		200, 160, 480, 320,
		0, 0, hInst, 0,
	)

	titleFont := makeFont(-22, true)
	bodyFont := makeFont(-14, false)
	btnFont := makeFont(-14, true)

	createChild("STATIC", "BT Touchpad for Windows", 0, 22, 18, 430, 30, mainHwnd, 0, hInst, titleFont)
	statusHwnd = createChild("STATIC", "Starting...", 0, 22, 54, 430, 24, mainHwnd, 0, hInst, bodyFont)

	hostname, _ := os.Hostname()
	infoTxt := fmt.Sprintf(
		"PC Name: %s   |   LAN IP: %s\r\n"+
			"Ports: TCP %d (Mouse/Keyboard)  •  UDP %d (Auto-Discovery)\r\n\r\n"+
			"On your phone: Tap the status pill -> Connect via USB / Offline LAN.\r\n"+
			"(Works 100%% offline — no Bluetooth and no Internet required!)",
		hostname, getLocalIP(), INPUT_PORT, DISCOVERY_PORT,
	)
	infoHwnd = createChild("STATIC", infoTxt, 0, 22, 86, 430, 76, mainHwnd, 0, hInst, bodyFont)

	createChild("BUTTON", "Install to PC && Shortcut", BS_PUSHBUTTON, 22, 178, 208, 36, mainHwnd, ID_BTN_INSTALL, hInst, btnFont)
	createChild("BUTTON", "Auto-Start with Windows", BS_PUSHBUTTON, 242, 178, 208, 36, mainHwnd, ID_BTN_AUTOSTART, hInst, btnFont)
	createChild("BUTTON", "Open Firewall Ports", BS_PUSHBUTTON, 22, 224, 152, 34, mainHwnd, ID_BTN_FIREWALL, hInst, btnFont)
	createChild("BUTTON", "Setup USB (ADB)", BS_PUSHBUTTON, 184, 224, 146, 34, mainHwnd, ID_BTN_USB, hInst, btnFont)
	createChild("BUTTON", "Quit", BS_PUSHBUTTON, 340, 224, 110, 34, mainHwnd, ID_BTN_QUIT, hInst, btnFont)

	refreshStatusUI()
	procShowWindow.Call(mainHwnd, SW_SHOW)
	procUpdateWindow.Call(mainHwnd)

	var m msg
	for {
		r, _, _ := procGetMessageW.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0)
		if int32(r) <= 0 {
			break
		}
		procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
		procDispatchMessageW.Call(uintptr(unsafe.Pointer(&m)))
	}
}
