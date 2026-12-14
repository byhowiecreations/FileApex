// fileapex-host is the Firefox native messaging helper of the FileApex browser extension.
// It answers one request with the port the running app serves on, read from share-port.json, and nothing else.
package main

import (
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"runtime"
)

const (
	extensionID    = "fileapex@local.fileapex"
	maxRequestSize = 4096
	minPort        = 1024
	maxPort        = 65535
	notRunning     = `{"error":"app not running"}`
)

func main() {
	if err := run(os.Stdin, os.Stdout, os.Args[1:], defaultPortFile()); err != nil {
		fmt.Fprintln(os.Stderr, "fileapex-host:", err)
		os.Exit(1)
	}
}

func defaultPortFile() string {
	home, _ := os.UserHomeDir()
	return portFilePath(runtime.GOOS, home, os.Getenv("LOCALAPPDATA"), os.Getenv("XDG_DATA_HOME"))
}

// portFilePath is where the app publishes its port, the same folder as DesktopPlatformPaths.
func portFilePath(goos, home, localAppData, xdgDataHome string) string {
	switch goos {
	case "windows":
		return localAppData + `\FileApex\share-port.json`
	case "darwin":
		return home + "/Library/Application Support/com.fileapex/share-port.json"
	default:
		if xdgDataHome != "" {
			return xdgDataHome + "/FileApex/share-port.json"
		}
		return home + "/.local/share/FileApex/share-port.json"
	}
}

// run answers one native messaging request. Firefox passes the calling add-on id as the last argument.
func run(in io.Reader, out io.Writer, args []string, portFile string) error {
	if len(args) == 0 || args[len(args)-1] != extensionID {
		return errors.New("caller is not the FileApex extension")
	}
	var header [4]byte
	if _, err := io.ReadFull(in, header[:]); err != nil {
		return fmt.Errorf("reading request length: %w", err)
	}
	size := binary.NativeEndian.Uint32(header[:])
	if size > maxRequestSize {
		return fmt.Errorf("request of %d bytes is too large", size)
	}
	if _, err := io.ReadFull(in, make([]byte, size)); err != nil {
		return fmt.Errorf("reading request: %w", err)
	}
	return reply(out, answer(portFile))
}

func answer(portFile string) string {
	data, err := os.ReadFile(portFile)
	if err != nil {
		return notRunning
	}
	var published struct {
		Port int `json:"port"`
	}
	if json.Unmarshal(data, &published) != nil || published.Port < minPort || published.Port > maxPort {
		return notRunning
	}
	return fmt.Sprintf(`{"port":%d}`, published.Port)
}

func reply(out io.Writer, body string) error {
	frame := make([]byte, 4, 4+len(body))
	binary.NativeEndian.PutUint32(frame, uint32(len(body)))
	_, err := out.Write(append(frame, body...))
	return err
}
