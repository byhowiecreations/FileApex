package main

import "testing"

func TestSanitizeWindowsSegment(t *testing.T) {
	cases := []struct {
		in   string
		want string
	}{
		{"Meeting 10:30.pdf", "Meeting 10_30.pdf"},
		{"What?.txt", "What_.txt"},
		{"a<b>c:d\"e|f?g*h.txt", "a_b_c_d_e_f_g_h.txt"},
		{"CON.txt", "file_CON.txt"},
		{"nul", "file_nul"},
		{"COM1.log", "file_COM1.log"},
		{"report.txt ", "report.txt"},
		{"report.txt.", "report.txt"},
		{"...", "file"},
		{"   ", "file"},
		{"normal_file (1).jpg", "normal_file (1).jpg"},
	}
	for _, tc := range cases {
		got := sanitizeWindowsSegment(tc.in)
		if got != tc.want {
			t.Errorf("sanitizeWindowsSegment(%q) = %q, want %q", tc.in, got, tc.want)
		}
	}
}
