package main

import (
	"archive/zip"
	"bytes"
	"io"
	"io/fs"
	"path"
	"strings"
	"unicode/utf8"
)

// Resolve only members of this archive. Bound compressed input, total expansion and output.
func openVPNBundle(data []byte) string {
	const limit = 1 << 20
	if len(data) > limit {
		return ""
	}
	archive, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil || len(archive.File) > 64 {
		return ""
	}
	files := map[string]string{}
	config := ""
	remaining := int64(limit)
	for _, entry := range archive.File {
		name := entry.Name
		if entry.FileInfo().IsDir() || strings.HasPrefix(name, "__MACOSX/") {
			continue
		}
		if !entry.Mode().IsRegular() || !fs.ValidPath(name) || strings.ContainsAny(name, "\\:") || entry.UncompressedSize64 > uint64(remaining) {
			return ""
		}
		if _, ok := files[name]; ok {
			return ""
		}
		f, err := entry.Open()
		if err != nil {
			return ""
		}
		raw, err := io.ReadAll(io.LimitReader(f, remaining+1))
		f.Close()
		remaining -= int64(len(raw))
		if err != nil || remaining < 0 {
			return ""
		}
		files[name] = string(raw)
		if strings.HasSuffix(strings.ToLower(name), ".ovpn") {
			if config != "" {
				return ""
			}
			config = name
		}
	}
	if config == "" {
		return ""
	}
	var out strings.Builder
	block := ""
	for _, line := range strings.Split(strings.ReplaceAll(files[config], "\r\n", "\n"), "\n") {
		trimmed := strings.TrimSpace(line)
		fields := strings.Fields(trimmed)
		if block != "" {
			if trimmed == "</"+block+">" {
				block = ""
			}
		} else if len(fields) > 0 {
			key := strings.TrimPrefix(fields[0], "--")
			switch key {
			case "ca", "cert", "key", "tls-auth", "tls-crypt", "tls-crypt-v2", "extra-certs", "crl-verify":
				if len(fields) < 2 {
					return ""
				}
				rest := strings.TrimSpace(strings.TrimPrefix(trimmed, fields[0]))
				if key == "tls-auth" && (strings.HasSuffix(rest, " 1") || strings.HasSuffix(rest, " 0")) {
					out.WriteString("key-direction " + rest[len(rest)-1:] + "\n")
					rest = strings.TrimSpace(rest[:len(rest)-1])
				}
				ref := strings.TrimPrefix(strings.Trim(rest, "\"'"), "./")
				if !fs.ValidPath(ref) {
					return ""
				}
				content, ok := files[path.Join(path.Dir(config), ref)]
				if !ok || strings.Contains(content, "</") || len(content)+out.Len() > limit {
					return ""
				}
				line = "<" + key + ">\n" + strings.TrimSpace(content) + "\n</" + key + ">"
			default:
				if strings.HasPrefix(trimmed, "<") && strings.HasSuffix(trimmed, ">") && trimmed != "<connection>" {
					block = strings.Trim(trimmed, "<>")
				}
			}
		}
		out.WriteString(line)
		out.WriteByte('\n')
		if out.Len() > limit {
			return ""
		}
	}
	result := out.String()
	if !utf8.ValidString(result) || strings.ContainsRune(result, 0) {
		return ""
	}
	return result
}
