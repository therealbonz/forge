//go:build !windows

package main

func startTray(onOpen func(), onQuit func()) func() {
	return func() {}
}
