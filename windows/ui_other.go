//go:build !windows

package main

import (
	"fmt"
	"log"
	"os/exec"
)

// منصات غير ويندوز (للتطوير والاختبار فقط): نفتح المتصفح ونبقى حتى يُغلق.
func acquireSingleInstance() bool { return true }

func fatalBox(msg string) { log.Fatal(msg) }

func runUI(a *app, url string, _ bool) {
	fmt.Println("افتح:", url)
	_ = exec.Command("xdg-open", url).Start()
	a.waitForBrowserClose()
}
