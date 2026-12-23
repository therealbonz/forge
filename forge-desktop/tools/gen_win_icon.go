//go:build ignore

package main

import (
	"bytes"
	"encoding/binary"
	"image"
	"image/color"
	"image/png"
	"log"
	"math"
	"os"
)

// Generates a crisp Forge icon (PNG-compressed ICO at 32x32 & 64x64)
// and a valid x86-64 Windows COFF .syso file containing RT_ICON + RT_GROUP_ICON
// so `GOOS=windows GOARCH=amd64 go build` embeds a real native app icon.

func renderForgeIcon(size int) []byte {
	img := image.NewNRGBA(image.Rect(0, 0, size, size))
	bg := color.NRGBA{11, 17, 27, 255}      // #0B111B
	panel := color.NRGBA{17, 24, 39, 255}   // #111827
	sky := color.NRGBA{56, 189, 248, 255}   // #38BDF8
	clearC := color.NRGBA{0, 0, 0, 0}

	s := float64(size)
	pad := s * 0.04
	radiusOuter := s * 0.24
	radiusInner := s * 0.19
	borderW := math.Max(2.0, s*0.06)

	inRoundedRect := func(x, y, margin, rad float64) bool {
		cx := x
		cy := y
		left := margin + rad
		right := s - margin - rad
		top := margin + rad
		bot := s - margin - rad
		if cx < left {
			cx = left
		} else if cx > right {
			cx = right
		}
		if cy < top {
			cy = top
		} else if cy > bot {
			cy = bot
		}
		dx := x - cx
		dy := y - cy
		return dx*dx+dy*dy <= rad*rad
	}

	// Normalized glyph "F" coordinates
	inF := func(nx, ny float64) bool {
		// Vertical stem
		if nx >= 0.30 && nx <= 0.45 && ny >= 0.24 && ny <= 0.78 {
			return true
		}
		// Top bar
		if nx >= 0.30 && nx <= 0.74 && ny >= 0.24 && ny <= 0.36 {
			return true
		}
		// Middle bar
		if nx >= 0.30 && nx <= 0.65 && ny >= 0.46 && ny <= 0.58 {
			return true
		}
		return false
	}

	for y := 0; y < size; y++ {
		for x := 0; x < size; x++ {
			fx, fy := float64(x)+0.5, float64(y)+0.5
			if !inRoundedRect(fx, fy, pad, radiusOuter) {
				img.SetNRGBA(x, y, clearC)
				continue
			}
			var c color.NRGBA
			if inRoundedRect(fx, fy, pad+borderW, radiusInner) {
				c = panel
			} else {
				c = sky
			}
			// Keep tiny dark rim outside border for crisp edges
			if !inRoundedRect(fx, fy, pad+1.0, radiusOuter-0.8) {
				c = bg
			}
			if inF(fx/s, fy/s) {
				c = sky
			}
			img.SetNRGBA(x, y, c)
		}
	}

	var buf bytes.Buffer
	if err := png.Encode(&buf, img); err != nil {
		log.Fatal(err)
	}
	return buf.Bytes()
}

func buildICO(pngs [][]byte, sizes []int) []byte {
	var out bytes.Buffer
	// ICONDIR header (6 bytes)
	_ = binary.Write(&out, binary.LittleEndian, uint16(0)) // reserved
	_ = binary.Write(&out, binary.LittleEndian, uint16(1)) // type = ICO
	_ = binary.Write(&out, binary.LittleEndian, uint16(len(pngs)))

	offset := uint32(6 + 16*len(pngs))
	for i, p := range pngs {
		sz := byte(sizes[i])
		if sizes[i] >= 256 {
			sz = 0
		}
		out.Write([]byte{sz, sz, 0, 0})
		_ = binary.Write(&out, binary.LittleEndian, uint16(1))  // planes
		_ = binary.Write(&out, binary.LittleEndian, uint16(32)) // bpp
		_ = binary.Write(&out, binary.LittleEndian, uint32(len(p)))
		_ = binary.Write(&out, binary.LittleEndian, offset)
		offset += uint32(len(p))
	}
	for _, p := range pngs {
		out.Write(p)
	}
	return out.Bytes()
}

func buildGroupIconData(pngs [][]byte, sizes []int) []byte {
	var buf bytes.Buffer
	_ = binary.Write(&buf, binary.LittleEndian, uint16(0)) // reserved
	_ = binary.Write(&buf, binary.LittleEndian, uint16(1)) // type = ICO
	_ = binary.Write(&buf, binary.LittleEndian, uint16(len(pngs)))
	for i, p := range pngs {
		sz := byte(sizes[i])
		if sizes[i] >= 256 {
			sz = 0
		}
		buf.Write([]byte{sz, sz, 0, 0})
		_ = binary.Write(&buf, binary.LittleEndian, uint16(1))
		_ = binary.Write(&buf, binary.LittleEndian, uint16(32))
		_ = binary.Write(&buf, binary.LittleEndian, uint32(len(p)))
		_ = binary.Write(&buf, binary.LittleEndian, uint16(i+1)) // resource ID
	}
	return buf.Bytes()
}

func align4(b *bytes.Buffer) {
	for b.Len()%4 != 0 {
		b.WriteByte(0)
	}
}

func writeResDir(b *bytes.Buffer, idEntries uint16) {
	_ = binary.Write(b, binary.LittleEndian, uint32(0)) // characteristics
	_ = binary.Write(b, binary.LittleEndian, uint32(0)) // timestamp
	_ = binary.Write(b, binary.LittleEndian, uint16(0)) // major
	_ = binary.Write(b, binary.LittleEndian, uint16(0)) // minor
	_ = binary.Write(b, binary.LittleEndian, uint16(0)) // named
	_ = binary.Write(b, binary.LittleEndian, idEntries)
}

func buildCOFFSyso(pngs [][]byte, sizes []int) []byte {
	// Resource tree layout:
	// Root (2 types: RT_ICON=3, RT_GROUP_ICON=14)
	//   Type RT_ICON -> len(pngs) ID dirs (1..N) -> Lang 0x0409 -> DataEntry -> PNG bytes
	//   Type RT_GROUP_ICON -> 1 ID dir (1) -> Lang 0x0409 -> DataEntry -> GRPICONDIR bytes
	groupData := buildGroupIconData(pngs, sizes)
	nIcons := len(pngs)

	var rsrc bytes.Buffer
	type entryRef struct {
		offsetPos int
		target    uint32
	}
	type dataRef struct {
		rvaPos    int
		dataStart uint32
		dataSize  uint32
	}
	var dirRefs []entryRef
	var dataRefs []dataRef
	const isDir = uint32(0x80000000)

	// Root dir: 2 entries
	writeResDir(&rsrc, 2)
	rtIconPos := rsrc.Len() + 4
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(3)) // RT_ICON
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))
	rtGroupPos := rsrc.Len() + 4
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(14)) // RT_GROUP_ICON
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))

	// RT_ICON dir
	rtIconOff := uint32(rsrc.Len())
	dirRefs = append(dirRefs, entryRef{rtIconPos, rtIconOff | isDir})
	writeResDir(&rsrc, uint16(nIcons))
	iconIDPositions := make([]int, nIcons)
	for i := 0; i < nIcons; i++ {
		iconIDPositions[i] = rsrc.Len() + 4
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(i+1))
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))
	}

	// RT_GROUP_ICON dir
	rtGroupOff := uint32(rsrc.Len())
	dirRefs = append(dirRefs, entryRef{rtGroupPos, rtGroupOff | isDir})
	writeResDir(&rsrc, 1)
	groupIDPos := rsrc.Len() + 4
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(1))
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))

	// Language dirs for each icon
	iconLangDataPos := make([]int, nIcons)
	for i := 0; i < nIcons; i++ {
		off := uint32(rsrc.Len())
		dirRefs = append(dirRefs, entryRef{iconIDPositions[i], off | isDir})
		writeResDir(&rsrc, 1)
		iconLangDataPos[i] = rsrc.Len() + 4
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0x0409))
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))
	}

	// Language dir for group icon
	grpLangOff := uint32(rsrc.Len())
	dirRefs = append(dirRefs, entryRef{groupIDPos, grpLangOff | isDir})
	writeResDir(&rsrc, 1)
	grpLangDataPos := rsrc.Len() + 4
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0x0409))
	_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))

	// Data entries
	for i, p := range pngs {
		off := uint32(rsrc.Len())
		dirRefs = append(dirRefs, entryRef{iconLangDataPos[i], off})
		rvaPos := rsrc.Len()
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0)) // RVA (patched + relocation)
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(len(p)))
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0)) // codepage
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0)) // reserved
		dataRefs = append(dataRefs, dataRef{rvaPos: rvaPos, dataSize: uint32(len(p))})
	}
	{
		off := uint32(rsrc.Len())
		dirRefs = append(dirRefs, entryRef{grpLangDataPos, off})
		rvaPos := rsrc.Len()
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(len(groupData)))
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))
		_ = binary.Write(&rsrc, binary.LittleEndian, uint32(0))
		dataRefs = append(dataRefs, dataRef{rvaPos: rvaPos, dataSize: uint32(len(groupData))})
	}

	// Payloads
	for i, p := range pngs {
		align4(&rsrc)
		dataRefs[i].dataStart = uint32(rsrc.Len())
		rsrc.Write(p)
	}
	align4(&rsrc)
	dataRefs[len(dataRefs)-1].dataStart = uint32(rsrc.Len())
	rsrc.Write(groupData)
	align4(&rsrc)

	rsrcBytes := rsrc.Bytes()
	for _, ref := range dirRefs {
		binary.LittleEndian.PutUint32(rsrcBytes[ref.offsetPos:ref.offsetPos+4], ref.target)
	}
	for _, ref := range dataRefs {
		binary.LittleEndian.PutUint32(rsrcBytes[ref.rvaPos:ref.rvaPos+4], ref.dataStart)
	}

	// Build x86-64 COFF object:
	// Header (20) + 1 SectionHeader (40) + rsrcBytes + relocs (10 * len(dataRefs)) + 1 symbol (18) + string table (4)
	var coff bytes.Buffer
	const hdrSize = 20
	const secHdrSize = 40
	rawPtr := uint32(hdrSize + secHdrSize)
	relocPtr := rawPtr + uint32(len(rsrcBytes))
	symPtr := relocPtr + uint32(len(dataRefs)*10)

	// IMAGE_FILE_HEADER
	_ = binary.Write(&coff, binary.LittleEndian, uint16(0x8664)) // AMD64
	_ = binary.Write(&coff, binary.LittleEndian, uint16(1))      // 1 section
	_ = binary.Write(&coff, binary.LittleEndian, uint32(0))      // timestamp
	_ = binary.Write(&coff, binary.LittleEndian, symPtr)         // PointerToSymbolTable
	_ = binary.Write(&coff, binary.LittleEndian, uint32(1))      // NumberOfSymbols
	_ = binary.Write(&coff, binary.LittleEndian, uint16(0))      // SizeOfOptionalHeader
	_ = binary.Write(&coff, binary.LittleEndian, uint16(0))      // Characteristics

	// IMAGE_SECTION_HEADER (.rsrc)
	secName := [8]byte{'.', 'r', 's', 'r', 'c', 0, 0, 0}
	coff.Write(secName[:])
	_ = binary.Write(&coff, binary.LittleEndian, uint32(0))                // VirtualSize
	_ = binary.Write(&coff, binary.LittleEndian, uint32(0))                // VirtualAddress
	_ = binary.Write(&coff, binary.LittleEndian, uint32(len(rsrcBytes)))   // SizeOfRawData
	_ = binary.Write(&coff, binary.LittleEndian, rawPtr)                   // PointerToRawData
	_ = binary.Write(&coff, binary.LittleEndian, relocPtr)                 // PointerToRelocations
	_ = binary.Write(&coff, binary.LittleEndian, uint32(0))                // PointerToLinenumbers
	_ = binary.Write(&coff, binary.LittleEndian, uint16(len(dataRefs)))    // NumberOfRelocations
	_ = binary.Write(&coff, binary.LittleEndian, uint16(0))                // NumberOfLinenumbers
	_ = binary.Write(&coff, binary.LittleEndian, uint32(0x40000040))       // INITIALIZED_DATA | MEM_READ

	coff.Write(rsrcBytes)

	// IMAGE_RELOCATION entries (IMAGE_REL_AMD64_ADDR32NB = 0x0003)
	for _, ref := range dataRefs {
		_ = binary.Write(&coff, binary.LittleEndian, uint32(ref.rvaPos))
		_ = binary.Write(&coff, binary.LittleEndian, uint32(0)) // Symbol index 0 (.rsrc)
		_ = binary.Write(&coff, binary.LittleEndian, uint16(0x0003))
	}

	// Symbol table: 1 symbol for .rsrc
	coff.Write(secName[:])
	_ = binary.Write(&coff, binary.LittleEndian, uint32(0)) // Value
	_ = binary.Write(&coff, binary.LittleEndian, int16(1))  // Section 1
	_ = binary.Write(&coff, binary.LittleEndian, uint16(0)) // Type
	coff.WriteByte(3)                                       // StorageClass = STATIC
	coff.WriteByte(0)                                       // Aux

	// Empty string table (size = 4)
	_ = binary.Write(&coff, binary.LittleEndian, uint32(4))

	return coff.Bytes()
}

func main() {
	sizes := []int{32, 64}
	pngs := [][]byte{
		renderForgeIcon(32),
		renderForgeIcon(64),
	}
	if err := os.WriteFile("forge.ico", buildICO(pngs, sizes), 0o644); err != nil {
		log.Fatal(err)
	}
	if err := os.WriteFile("resource_windows_amd64.syso", buildCOFFSyso(pngs, sizes), 0o644); err != nil {
		log.Fatal(err)
	}
	log.Println("Generated forge.ico and resource_windows_amd64.syso")
}
