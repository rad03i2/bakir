package main

import (
	"io"
	"net/http"
	"net/http/cookiejar"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func startTest(t *testing.T) (*app, *http.Client, string) {
	t.Helper()
	dir := t.TempDir()
	a, err := newApp(filepath.Join(dir, "data"), filepath.Join(dir, "exports"))
	if err != nil {
		t.Fatal(err)
	}
	ln, err := a.listen()
	if err != nil {
		t.Fatal(err)
	}
	go http.Serve(ln, a.handler())
	t.Cleanup(func() { ln.Close() })
	jar, _ := cookiejar.New(nil)
	return a, &http.Client{Jar: jar, CheckRedirect: func(*http.Request, []*http.Request) error { return nil }}, "http://" + a.addr
}

func do(t *testing.T, c *http.Client, method, url, body string, hdr map[string]string) (int, string) {
	t.Helper()
	req, _ := http.NewRequest(method, url, strings.NewReader(body))
	for k, v := range hdr {
		req.Header.Set(k, v)
	}
	resp, err := c.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, string(b)
}

var xr = map[string]string{"X-Requested-With": "bakir"}

func TestRequiresTokenCookie(t *testing.T) {
	a, c, base := startTest(t)
	if code, _ := do(t, c, "GET", base+"/api/db", "", nil); code != http.StatusUnauthorized {
		t.Fatalf("بلا كوكي يجب 401، حصلنا %d", code)
	}
	if code, _ := do(t, c, "GET", base+"/?t=wrong", "", nil); code != http.StatusForbidden {
		t.Fatalf("رمز خاطئ يجب 403، حصلنا %d", code)
	}
	// الرمز الصحيح يضبط الكوكي ويحوّل إلى الصفحة الرئيسية
	code, body := do(t, c, "GET", a.startURL(), "", nil)
	if code != 200 || !strings.Contains(body, "<html") {
		t.Fatalf("الصفحة الرئيسية لم تُخدم: %d", code)
	}
	if code, _ := do(t, c, "GET", base+"/api/info", "", xr); code != 200 {
		t.Fatalf("بعد الكوكي يجب 200، حصلنا %d", code)
	}
}

func TestHostHeaderRejected(t *testing.T) {
	a, c, base := startTest(t)
	do(t, c, "GET", a.startURL(), "", nil)
	req, _ := http.NewRequest("GET", base+"/api/info", nil)
	req.Host = "evil.example.com"
	resp, err := c.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusForbidden {
		t.Fatalf("Host غريب يجب 403، حصلنا %d", resp.StatusCode)
	}
}

func TestWriteRequiresCustomHeader(t *testing.T) {
	a, c, base := startTest(t)
	do(t, c, "GET", a.startURL(), "", nil)
	if code, _ := do(t, c, "PUT", base+"/api/db", `{}`, nil); code != http.StatusForbidden {
		t.Fatalf("PUT بلا X-Requested-With يجب 403، حصلنا %d", code)
	}
}

func TestDBRoundTripAndBackups(t *testing.T) {
	a, c, base := startTest(t)
	do(t, c, "GET", a.startURL(), "", nil)
	if code, _ := do(t, c, "GET", base+"/api/db", "", xr); code != http.StatusNotFound {
		t.Fatalf("قبل أول حفظ يجب 404، حصلنا %d", code)
	}
	if code, _ := do(t, c, "PUT", base+"/api/db", `not json`, xr); code != http.StatusBadRequest {
		t.Fatalf("JSON تالف يجب 400، حصلنا %d", code)
	}
	if code, _ := do(t, c, "PUT", base+"/api/db", `{"v":1}`, xr); code != http.StatusNoContent {
		t.Fatalf("PUT فشل: %d", code)
	}
	if code, _ := do(t, c, "PUT", base+"/api/db", `{"v":2}`, xr); code != http.StatusNoContent {
		t.Fatalf("PUT 2 فشل: %d", code)
	}
	code, body := do(t, c, "GET", base+"/api/db", "", xr)
	if code != 200 || body != `{"v":2}` {
		t.Fatalf("قراءة غير مطابقة: %d %q", code, body)
	}
	// النسخة الاحتياطية اليومية تحتوي الحالة السابقة (v1) وتُنشأ مرة واحدة باليوم
	bk := filepath.Join(a.dataDir, "backups", "data-"+time.Now().Format("2006-01-02")+".json")
	b, err := os.ReadFile(bk)
	if err != nil || string(b) != `{"v":1}` {
		t.Fatalf("النسخة الاحتياطية غير صحيحة: %v %q", err, b)
	}
	// لا بقايا ملفات مؤقتة
	tmps, _ := filepath.Glob(filepath.Join(a.dataDir, "*.tmp"))
	if len(tmps) != 0 {
		t.Fatalf("بقايا ملفات مؤقتة: %v", tmps)
	}
}

func TestSaveSanitizesAndNeverOverwrites(t *testing.T) {
	a, c, base := startTest(t)
	do(t, c, "GET", a.startURL(), "", nil)
	var paths []string
	for i := 0; i < 2; i++ {
		code, body := do(t, c, "POST", base+"/api/save?name=..%2F..%2Fevil%3A.csv", "x,y", xr)
		if code != 200 {
			t.Fatalf("save: %d", code)
		}
		paths = append(paths, body)
	}
	entries, _ := os.ReadDir(a.exportDir)
	if len(entries) != 2 {
		t.Fatalf("يجب ملفان في مجلد التصدير، وجدنا %d", len(entries))
	}
	for _, e := range entries {
		if strings.ContainsAny(e.Name(), `/\:`) {
			t.Fatalf("اسم غير آمن: %s", e.Name())
		}
	}
	if _, err := os.Stat(filepath.Join(a.exportDir, "..", "evil.csv")); err == nil {
		t.Fatal("خرج الملف من مجلد التصدير")
	}
}

func TestSafeName(t *testing.T) {
	cases := map[string]string{
		"المخزن-2026-12-02.csv": "المخزن-2026-12-02.csv",
		`a\b/c:d*e?.json`:       "c_d_e_.json",
		"..":                    "",
	}
	for in, want := range cases {
		got := safeName(in)
		if want == "" {
			if !strings.HasPrefix(got, "export-") {
				t.Errorf("safeName(%q)=%q", in, got)
			}
			continue
		}
		if got != want {
			t.Errorf("safeName(%q)=%q، المتوقع %q", in, got, want)
		}
	}
}
