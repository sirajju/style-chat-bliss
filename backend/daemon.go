//go:build standalone

package main

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"
)

type instance struct {
	PID         int
	Origin      string
	Fingerprint string
}

func (i instance) print() {
	fmt.Printf("Bliss running (PID %d) at %s\n", i.PID, i.Origin)
	if i.Fingerprint != "" {
		fmt.Println("Self-signed certificate SHA-256:", i.Fingerprint)
	}
}

func main() {
	exe, err := os.Executable()
	if err != nil {
		log.Fatal(err)
	}
	if err := command(exe, os.Args[1:]); err != nil {
		log.Fatal(err)
	}
}

func command(exe string, args []string) error {
	dir := filepath.Dir(exe)
	state := filepath.Join(dir, ".bliss")
	socket := filepath.Join(state, "control.sock")
	action := "start"
	if len(args) > 0 && !strings.HasPrefix(args[0], "-") {
		action, args = args[0], args[1:]
	}
	if action == "reports" {
		return reportCommand(socket, args)
	}
	var lan string
	foreground := false
	for _, arg := range args {
		switch {
		case arg == "--foreground":
			foreground = true
		case arg == "--lan":
			lan = "auto"
		case strings.HasPrefix(arg, "--lan=") && len(arg) > 6:
			lan = arg[6:]
		case arg == "--help" || arg == "-h":
			fmt.Println("bliss [start|restart] [--lan[=PRIVATE_IPV4]] [--foreground]\nbliss status | stop\n" + reportHelp)
			return nil
		default:
			return fmt.Errorf("unknown option %s (see --help)", arg)
		}
	}
	switch action {
	case "start", "stop", "status", "restart":
	default:
		return fmt.Errorf("unknown command %s (see --help)", action)
	}
	syscall.Umask(0077)
	if err := os.MkdirAll(state, 0700); err != nil {
		return err
	}
	info, err := os.Lstat(state)
	if err != nil {
		return err
	}
	if !info.IsDir() || info.Mode().Perm()&0077 != 0 || info.Sys().(*syscall.Stat_t).Uid != uint32(os.Geteuid()) {
		return fmt.Errorf("%s must be a private directory owned by this user", state)
	}
	if lan != "" {
		lan, err = privateAddress(lan)
		if err != nil {
			return err
		}
	}
	current, err := control(socket, action == "stop" || action == "restart")
	if err != nil {
		return err
	}
	if action == "stop" || action == "status" {
		if current.PID == 0 {
			fmt.Println("Bliss is stopped")
		} else if action == "stop" {
			fmt.Println("Bliss stopped")
		} else {
			current.print()
		}
		return nil
	}
	if current.PID != 0 {
		if action == "start" {
			if lan != "" && current.Origin != "https://"+lan+":8090" {
				return fmt.Errorf("already running at %s, use ./bliss restart --lan=%s", current.Origin, lan)
			}
			current.print()
			return nil
		}
		if lan == "" && current.Fingerprint != "" {
			lan = strings.TrimSuffix(strings.TrimPrefix(current.Origin, "https://"), ":8090")
		}
	}
	if !foreground {
		return detach(exe, state, lan)
	}
	if os.Getenv("BLISS_DB") == "" {
		os.Setenv("BLISS_DB", filepath.Join(dir, "bliss.db"))
	}
	return runStandalone(state, lan)
}

func control(path string, stop bool) (instance, error) {
	var info instance
	conn, err := net.DialTimeout("unix", path, time.Second)
	if errors.Is(err, os.ErrNotExist) || errors.Is(err, syscall.ECONNREFUSED) {
		return info, nil
	}
	if err != nil {
		return info, err
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(10 * time.Second))
	if err := json.NewDecoder(conn).Decode(&info); err != nil {
		return info, err
	}
	if stop {
		if _, err := io.WriteString(conn, "stop\n"); err != nil {
			return info, err
		}
		if _, err := io.Copy(io.Discard, conn); err != nil {
			return info, err
		}
	}
	return info, nil
}

func detach(exe, state, lan string) error {
	path := filepath.Join(state, "bliss.log")
	output, err := os.OpenFile(path, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0600)
	if err != nil {
		return err
	}
	defer output.Close()
	args := []string{"--foreground"}
	if lan != "" {
		args = append(args, "--lan="+lan)
	}
	cmd := exec.Command(exe, args...)
	cmd.Stdout, cmd.Stderr = output, output
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	if err := cmd.Start(); err != nil {
		return err
	}
	done := make(chan error, 1)
	go func() { done <- cmd.Wait() }()
	deadline := time.After(15 * time.Second)
	ticker := time.NewTicker(100 * time.Millisecond)
	defer ticker.Stop()
	for {
		select {
		case <-done:
			return fmt.Errorf("startup failed, see %s", path)
		case <-deadline:
			return fmt.Errorf("startup pending, check ./bliss status and %s", path)
		case <-ticker.C:
			info, err := control(filepath.Join(state, "control.sock"), false)
			if err == nil && info.PID != 0 {
				info.print()
				return nil
			}
		}
	}
}

func runStandalone(state, lan string) error {
	stopClient := make(chan net.Conn, 1)
	defer func() {
		select {
		case client := <-stopClient:
			client.Close()
		default:
		}
	}()
	lock, err := os.OpenFile(filepath.Join(state, "run.lock"), os.O_CREATE|os.O_RDWR, 0600)
	if err != nil {
		return err
	}
	defer lock.Close()
	if err := syscall.Flock(int(lock.Fd()), syscall.LOCK_EX|syscall.LOCK_NB); err != nil {
		return fmt.Errorf("another instance is starting or stopping: %w", err)
	}
	path := filepath.Join(state, "control.sock")
	if file, err := os.Lstat(path); err == nil && file.Mode()&os.ModeSocket != 0 {
		if err := os.Remove(path); err != nil {
			return err
		}
	}
	addr, origin := localAddress, "http://"+localAddress
	var certFile, fingerprint string
	if lan != "" {
		addr = net.JoinHostPort(lan, "8090")
		origin = "https://" + addr
		certFile, fingerprint, err = certificate(state, lan)
		if err != nil {
			return err
		}
	}
	os.Setenv("BLISS_ADDR", addr)
	os.Setenv("BLISS_ORIGIN", origin)
	os.Unsetenv("BLISS_DEV_INSECURE_COOKIE")
	if lan == "" {
		os.Setenv("BLISS_DEV_INSECURE_COOKIE", "1")
	}
	_, extraHosts, err := extraOrigins()
	if err != nil {
		return err
	}
	info := instance{os.Getpid(), origin, fingerprint}
	serve(func(server *http.Server, app *server) error {
		server.Handler = standaloneHandler(server.Handler, addr, extraHosts...)
		listener, err := net.Listen("tcp4", addr)
		if err != nil {
			return err
		}
		defer listener.Close()
		ctl, err := net.Listen("unix", path)
		if err != nil {
			return err
		}
		defer ctl.Close()
		ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
		defer cancel()
		// Let long-running event streams exit promptly during graceful shutdown.
		wrapped := server.Handler
		server.Handler = http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			if r.URL.Path == "/api/events" {
				stream, finish := context.WithCancel(r.Context())
				defer finish()
				stop := context.AfterFunc(ctx, finish)
				defer stop()
				r = r.WithContext(stream)
			}
			wrapped.ServeHTTP(w, r)
		})
		go func() {
			for {
				conn, err := ctl.Accept()
				if err != nil {
					return
				}
				conn.SetDeadline(time.Now().Add(2 * time.Second))
				json.NewEncoder(conn).Encode(info)
				line, _ := bufio.NewReader(conn).ReadString('\n')
				if strings.HasPrefix(line, "reports") {
					app.handleReportCommand(conn, line)
				}
				if line == "stop\n" {
					stopClient <- conn
					cancel()
					return
				}
				conn.Close()
			}
		}()
		info.print()
		finished := make(chan error, 1)
		go func() {
			if certFile != "" {
				finished <- server.ServeTLS(listener, certFile, certFile)
			} else {
				finished <- server.Serve(listener)
			}
		}()
		select {
		case err := <-finished:
			return err
		case <-ctx.Done():
			shutdown, release := context.WithTimeout(context.Background(), 4*time.Second)
			defer release()
			if err := server.Shutdown(shutdown); err != nil {
				return server.Close()
			}
			return nil
		}
	})
	return nil
}
