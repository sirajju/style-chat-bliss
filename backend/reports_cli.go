//go:build standalone

package main

import (
	"context"
	"encoding/json"
	"fmt"
	"net"
	"strings"
	"time"
)

const reportHelp = "bliss reports [dismiss|remove REPORT_ID]"

type reportResult struct {
	Items []reportItem
	Error string
}

func reportCommand(path string, args []string) error {
	if len(args) != 0 && (len(args) != 2 || (args[0] != "dismiss" && args[0] != "remove") || len(args[1]) != 16 || strings.ContainsAny(args[1], " \r\n\t")) {
		return fmt.Errorf("usage: %s", reportHelp)
	}
	conn, err := net.DialTimeout("unix", path, time.Second)
	if err != nil {
		return fmt.Errorf("start Bliss before reviewing reports: %w", err)
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(10 * time.Second))
	d := json.NewDecoder(conn)
	var info instance
	if err = d.Decode(&info); err != nil {
		return err
	}
	if _, err = fmt.Fprintln(conn, strings.Join(append([]string{"reports"}, args...), " ")); err != nil {
		return err
	}
	var result reportResult
	if err = d.Decode(&result); err != nil {
		return err
	}
	if result.Error != "" {
		return fmt.Errorf("%s", result.Error)
	}
	if len(args) > 0 {
		fmt.Println("Report resolved.")
		return nil
	}
	if len(result.Items) == 0 {
		fmt.Println("No pending reports.")
	}
	for _, item := range result.Items {
		fmt.Printf("%s  %s  %s  sender=%+q\n  %+q\n", item.ID, time.Unix(item.Created, 0).Format(time.RFC3339), item.Reason, item.Author, item.Text)
	}
	return nil
}

func (s *server) handleReportCommand(conn net.Conn, line string) {
	ctx, cancel := context.WithTimeout(context.Background(), time.Second)
	defer cancel()
	var result reportResult
	parts := strings.Fields(line)
	if len(parts) == 1 {
		items, err := s.pendingReports(ctx, "", "")
		if err != nil {
			result.Error = "Could not read reports."
		} else {
			result.Items = items
		}
	} else if len(parts) != 3 || s.decideReport(ctx, "", "", parts[2], parts[1]) != nil {
		result.Error = "Unable to resolve report. Refresh with ./bliss reports."
	}
	json.NewEncoder(conn).Encode(result)
}
