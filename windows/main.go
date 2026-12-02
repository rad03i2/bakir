// المخزن — برنامج ويندوز.
// ملف exe واحد: يضمّن الواجهة، ويشغّل خادماً محلياً صغيراً لحفظ البيانات،
// ويعرض الواجهة في نافذة WebView2 (أو متصفح Edge/Chrome إن لم تتوفر).
package main

import (
	"flag"
	"log"
	"net/http"
	"os"
	"path/filepath"
)

func defaultDirs() (dataDir, exportDir string) {
	if d := os.Getenv("BAKIR_DATA_DIR"); d != "" {
		dataDir = d
	} else {
		cfg, err := os.UserConfigDir()
		if err != nil {
			cfg = "."
		}
		dataDir = filepath.Join(cfg, "Makhzan")
	}
	if d := os.Getenv("BAKIR_EXPORT_DIR"); d != "" {
		exportDir = d
	} else if home, err := os.UserHomeDir(); err == nil {
		exportDir = filepath.Join(home, "Documents", "Makhzan")
	} else {
		exportDir = filepath.Join(dataDir, "exports")
	}
	return
}

func main() {
	forceBrowser := flag.Bool("browser", false, "افتح الواجهة في المتصفح بدل نافذة البرنامج")
	flag.Parse()

	if !acquireSingleInstance() {
		return
	}
	dataDir, exportDir := defaultDirs()
	a, err := newApp(dataDir, exportDir)
	if err != nil {
		fatalBox("تعذّر تجهيز مجلد البيانات:\n" + dataDir + "\n\n" + err.Error())
	}
	ln, err := a.listen()
	if err != nil {
		fatalBox("تعذّر تشغيل الخادم المحلي:\n" + err.Error())
	}
	go func() {
		if err := http.Serve(ln, a.handler()); err != nil {
			log.Println(err)
		}
	}()
	runUI(a, a.startURL(), *forceBrowser)
}
