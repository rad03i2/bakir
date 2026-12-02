//go:build windows

package main

import (
	"os"
	"os/exec"
	"path/filepath"
	"syscall"

	webview2 "github.com/jchv/go-webview2"
	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

// معرّف الأيقونة داخل الموارد (manifest=1، مجموعة الأيقونات=2) انظر tools/build-windows.sh
const iconResourceID = 2

func messageBox(text string, flags uint32) {
	t, _ := windows.UTF16PtrFromString(text)
	c, _ := windows.UTF16PtrFromString("المخزن")
	_, _ = windows.MessageBox(0, t, c, flags|windows.MB_SETFOREGROUND)
}

func fatalBox(msg string) {
	messageBox(msg, windows.MB_OK|windows.MB_ICONERROR)
	os.Exit(1)
}

// نسخة واحدة فقط من البرنامج (وإلا سيكتب اثنان على نفس ملف البيانات).
func acquireSingleInstance() bool {
	name, _ := windows.UTF16PtrFromString(`Local\MakhzanSingleInstance`)
	_, err := windows.CreateMutex(nil, false, name)
	if err == windows.ERROR_ALREADY_EXISTS {
		messageBox("البرنامج يعمل بالفعل.", windows.MB_OK|windows.MB_ICONINFORMATION)
		return false
	}
	return true
}

// هل مشغّل WebView2 مثبت؟ (مثبّت افتراضياً في ويندوز 11 وأغلب ويندوز 10)
func webview2Installed() bool {
	const guid = `{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}`
	paths := []struct {
		root registry.Key
		path string
	}{
		{registry.LOCAL_MACHINE, `SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\` + guid},
		{registry.LOCAL_MACHINE, `SOFTWARE\Microsoft\EdgeUpdate\Clients\` + guid},
		{registry.CURRENT_USER, `Software\Microsoft\EdgeUpdate\Clients\` + guid},
	}
	for _, p := range paths {
		k, err := registry.OpenKey(p.root, p.path, registry.QUERY_VALUE)
		if err != nil {
			continue
		}
		v, _, err := k.GetStringValue("pv")
		k.Close()
		if err == nil && v != "" && v != "0.0.0.0" {
			return true
		}
	}
	return false
}

func runUI(a *app, url string, forceBrowser bool) {
	a.reveal = func(path string) {
		// يفتح مستكشف الملفات مع تحديد الملف المصدَّر
		cmd := exec.Command("explorer.exe", "/select,"+path)
		cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: false}
		_ = cmd.Start()
	}
	if !forceBrowser && webview2Installed() {
		w := webview2.NewWithOptions(webview2.WebViewOptions{
			DataPath:  filepath.Join(a.dataDir, "webview"),
			AutoFocus: true,
			WindowOptions: webview2.WindowOptions{
				Title: "المخزن", Width: 1280, Height: 800, Center: true, IconId: iconResourceID,
			},
		})
		if w != nil {
			defer w.Destroy()
			w.SetSize(1280, 800, webview2.HintNone)
			w.Navigate(url)
			w.Run()
			return
		}
	}
	openInBrowser(a, url)
	a.waitForBrowserClose()
}

// نافذة بديلة: Edge أو Chrome بوضع التطبيق، وإلا المتصفح الافتراضي.
func openInBrowser(a *app, url string) {
	pf, pf86, local := os.Getenv("ProgramFiles"), os.Getenv("ProgramFiles(x86)"), os.Getenv("LocalAppData")
	candidates := []string{
		filepath.Join(pf86, `Microsoft\Edge\Application\msedge.exe`),
		filepath.Join(pf, `Microsoft\Edge\Application\msedge.exe`),
		filepath.Join(pf, `Google\Chrome\Application\chrome.exe`),
		filepath.Join(pf86, `Google\Chrome\Application\chrome.exe`),
		filepath.Join(local, `Google\Chrome\Application\chrome.exe`),
	}
	for _, exe := range candidates {
		if _, err := os.Stat(exe); err == nil {
			cmd := exec.Command(exe, "--app="+url, "--user-data-dir="+filepath.Join(a.dataDir, "browser-profile"), "--no-first-run")
			if cmd.Start() == nil {
				return
			}
		}
	}
	_ = exec.Command("rundll32", "url.dll,FileProtocolHandler", url).Start()
}
