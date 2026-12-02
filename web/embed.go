// Package web يضمّن واجهة المخزن (HTML/CSS/JS) داخل ملف exe الواحد.
// نفس الملفات تُنسخ إلى assets تطبيق أندرويد — واجهة واحدة لكلا المنصتين.
package web

import "embed"

//go:embed index.html css js icons
var Files embed.FS
