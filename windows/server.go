package main

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"io/fs"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"bakir/web"
)

const (
	appVersion  = "0.1.0"
	maxDBBytes  = 64 << 20  // 64MB
	maxSaveSize = 128 << 20 // 128MB
	keepBackups = 30
)

// app: الخادم المحلي الذي يخدم الواجهة ويحفظ البيانات في ملف على القرص.
// يستمع على 127.0.0.1 فقط، ويحميه رمز عشوائي لكل تشغيل + فحص Host.
type app struct {
	dataDir   string
	exportDir string
	token     string
	addr      string // 127.0.0.1:PORT

	mu       sync.Mutex // يسلسل عمليات القراءة/الكتابة على data.json
	lastPing atomic.Int64
	pinged   atomic.Bool
	started  time.Time

	// يُملأ من منصة ويندوز: يفتح مستكشف الملفات على الملف المحفوظ
	reveal func(path string)
}

func newApp(dataDir, exportDir string) (*app, error) {
	for _, d := range []string{dataDir, exportDir} {
		if err := os.MkdirAll(d, 0o755); err != nil {
			return nil, err
		}
	}
	b := make([]byte, 24)
	if _, err := rand.Read(b); err != nil {
		return nil, err
	}
	return &app{dataDir: dataDir, exportDir: exportDir, token: hex.EncodeToString(b), started: time.Now()}, nil
}

func (a *app) dbPath() string { return filepath.Join(a.dataDir, "data.json") }

func (a *app) listen() (net.Listener, error) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return nil, err
	}
	a.addr = ln.Addr().String()
	return ln, nil
}

func (a *app) startURL() string { return "http://" + a.addr + "/?t=" + a.token }

func (a *app) handler() http.Handler {
	mux := http.NewServeMux()
	sub, _ := fs.Sub(web.Files, ".")
	mux.Handle("/", http.FileServer(http.FS(sub)))
	mux.HandleFunc("/api/info", a.apiInfo)
	mux.HandleFunc("/api/db", a.apiDB)
	mux.HandleFunc("/api/save", a.apiSave)
	mux.HandleFunc("/api/ping", a.apiPing)
	return a.guard(mux)
}

// guard: يمنع أي موقع/برنامج آخر من قراءة بياناتك عبر localhost.
func (a *app) guard(next http.Handler) http.Handler {
	_, port, _ := net.SplitHostPort(a.addr)
	okHosts := map[string]bool{a.addr: true, "localhost:" + port: true}
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !okHosts[r.Host] { // يمنع DNS-rebinding
			http.Error(w, "forbidden host", http.StatusForbidden)
			return
		}
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("X-Content-Type-Options", "nosniff")
		if t := r.URL.Query().Get("t"); t != "" {
			if subtle.ConstantTimeCompare([]byte(t), []byte(a.token)) != 1 {
				http.Error(w, "forbidden", http.StatusForbidden)
				return
			}
			http.SetCookie(w, &http.Cookie{Name: "bk", Value: a.token, Path: "/", HttpOnly: true, SameSite: http.SameSiteStrictMode})
			http.Redirect(w, r, "/", http.StatusFound)
			return
		}
		c, err := r.Cookie("bk")
		if err != nil || subtle.ConstantTimeCompare([]byte(c.Value), []byte(a.token)) != 1 {
			http.Error(w, "unauthorized", http.StatusUnauthorized)
			return
		}
		if strings.HasPrefix(r.URL.Path, "/api/") && r.Method != http.MethodGet && r.Header.Get("X-Requested-With") != "bakir" {
			http.Error(w, "missing header", http.StatusForbidden)
			return
		}
		next.ServeHTTP(w, r)
	})
}

func writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	_ = json.NewEncoder(w).Encode(v)
}

func (a *app) apiInfo(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, map[string]string{"app": "bakir", "version": appVersion, "dataPath": a.dbPath(), "exportDir": a.exportDir})
}

func (a *app) apiPing(w http.ResponseWriter, r *http.Request) {
	a.pinged.Store(true)
	a.lastPing.Store(time.Now().UnixNano())
	w.WriteHeader(http.StatusNoContent)
}

func (a *app) apiDB(w http.ResponseWriter, r *http.Request) {
	switch r.Method {
	case http.MethodGet:
		a.mu.Lock()
		data, err := os.ReadFile(a.dbPath())
		a.mu.Unlock()
		if os.IsNotExist(err) {
			http.Error(w, "no data yet", http.StatusNotFound)
			return
		}
		if err != nil {
			http.Error(w, err.Error(), http.StatusInternalServerError)
			return
		}
		w.Header().Set("Content-Type", "application/json; charset=utf-8")
		_, _ = w.Write(data)
	case http.MethodPut:
		body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxDBBytes))
		if err != nil {
			http.Error(w, "body too large or unreadable", http.StatusRequestEntityTooLarge)
			return
		}
		if !json.Valid(body) {
			http.Error(w, "invalid json", http.StatusBadRequest)
			return
		}
		if err := a.writeDB(body); err != nil {
			http.Error(w, err.Error(), http.StatusInternalServerError)
			return
		}
		w.WriteHeader(http.StatusNoContent)
	default:
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
	}
}

// writeDB: كتابة ذرّية (ملف مؤقت ثم إعادة تسمية) + نسخة احتياطية يومية.
func (a *app) writeDB(body []byte) error {
	a.mu.Lock()
	defer a.mu.Unlock()
	a.dailyBackup()
	tmp, err := os.CreateTemp(a.dataDir, "data-*.tmp")
	if err != nil {
		return err
	}
	tmpName := tmp.Name()
	if _, err = tmp.Write(body); err == nil {
		err = tmp.Sync()
	}
	if cerr := tmp.Close(); err == nil {
		err = cerr
	}
	if err != nil {
		_ = os.Remove(tmpName)
		return err
	}
	if err := os.Rename(tmpName, a.dbPath()); err != nil {
		_ = os.Remove(tmpName)
		return err
	}
	return nil
}

// dailyBackup: أول كتابة في اليوم تنسخ الحالة السابقة إلى backups/ (يحتفظ بآخر 30 يوماً).
func (a *app) dailyBackup() {
	cur, err := os.ReadFile(a.dbPath())
	if err != nil || len(cur) == 0 {
		return
	}
	dir := filepath.Join(a.dataDir, "backups")
	if os.MkdirAll(dir, 0o755) != nil {
		return
	}
	dst := filepath.Join(dir, "data-"+time.Now().Format("2006-01-02")+".json")
	if _, err := os.Stat(dst); err == nil {
		return
	}
	if os.WriteFile(dst, cur, 0o644) != nil {
		return
	}
	files, _ := filepath.Glob(filepath.Join(dir, "data-*.json"))
	sort.Strings(files)
	for len(files) > keepBackups {
		_ = os.Remove(files[0])
		files = files[1:]
	}
}

var badNameChars = regexp.MustCompile(`[\\/:*?"<>|\x00-\x1f]`)

// safeName: يمنع الخروج من مجلد التصدير ويحذف المحارف الممنوعة في ويندوز.
func safeName(name string) string {
	name = filepath.Base(strings.ReplaceAll(name, "\\", "/"))
	name = strings.TrimSpace(badNameChars.ReplaceAllString(name, "_"))
	name = strings.Trim(name, ". ")
	if name == "" {
		name = "export-" + time.Now().Format("20060102-150405")
	}
	return name
}

// uniquePath: لا يستبدل ملفاً موجوداً (يضيف (1) (2) ...).
func uniquePath(dir, name string) string {
	ext := filepath.Ext(name)
	base := strings.TrimSuffix(name, ext)
	p := filepath.Join(dir, name)
	for i := 1; ; i++ {
		if _, err := os.Stat(p); os.IsNotExist(err) {
			return p
		}
		p = filepath.Join(dir, fmt.Sprintf("%s (%d)%s", base, i, ext))
	}
}

func (a *app) apiSave(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxSaveSize))
	if err != nil {
		http.Error(w, "body too large", http.StatusRequestEntityTooLarge)
		return
	}
	path := uniquePath(a.exportDir, safeName(r.URL.Query().Get("name")))
	if err := os.WriteFile(path, body, 0o644); err != nil {
		http.Error(w, err.Error(), http.StatusInternalServerError)
		return
	}
	if a.reveal != nil {
		a.reveal(path)
	}
	writeJSON(w, map[string]string{"path": path})
}

// waitForBrowserClose: عند استعمال المتصفح كنافذة بديلة، يخرج البرنامج حين تتوقف النبضات.
func (a *app) waitForBrowserClose() {
	for {
		time.Sleep(2 * time.Second)
		if a.pinged.Load() {
			if time.Since(time.Unix(0, a.lastPing.Load())) > 20*time.Second {
				return
			}
		} else if time.Since(a.started) > 2*time.Minute {
			return
		}
	}
}
