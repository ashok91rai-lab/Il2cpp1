use serde::Serialize;
use std::sync::atomic::{AtomicBool, Ordering};

use crate::error::{ParseError, ParseResult, SafeReader};

const ELF_MAGIC: [u8; 4] = [0x7F, b'E', b'L', b'F'];
const PT_LOAD: u32 = 1;
const PT_DYNAMIC: u32 = 2;
const PT_NOTE: u32 = 4;
const SHT_SYMTAB: u32 = 2;
const SHT_STRTAB: u32 = 3;
const SHT_NOTE: u32 = 7;
const SHT_DYNSYM: u32 = 11;
const DT_NULL: u64 = 0;
const DT_NEEDED: u64 = 1;
const DT_STRTAB: u64 = 5;
const DT_STRSZ: u64 = 10;
const DT_SONAME: u64 = 14;

const IL2CPP_MARKERS: [&str; 6] = [
    "il2cpp_",
    "g_coderegistration",
    "g_metadataregistration",
    "jni_onload",
    "unity",
    "mono_",
];

#[derive(Debug, Clone, Serialize)]
pub struct ElfSegment {
    pub index: usize,
    pub raw_type: u32,
    pub file_offset: u64,
    pub virtual_address: u64,
    pub file_size: u64,
    pub mem_size: u64,
    pub flags: String,
    pub align: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct ElfSection {
    pub index: usize,
    pub name: String,
    pub raw_type: u32,
    pub virtual_address: u64,
    pub file_offset: u64,
    pub size: u64,
    pub link: u32,
    pub entry_size: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct ElfSymbol {
    pub name: String,
    pub table_source: String,
    pub virtual_address: Option<u64>,
    pub rva: Option<u64>,
    pub file_offset: Option<u64>,
    pub size: u64,
    pub is_il2cpp_relevant: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct ElfSummary {
    pub file_name: String,
    pub elf_class: u8,
    pub little_endian: bool,
    pub elf_type: u16,
    pub machine: u16,
    pub machine_name: String,
    pub entry_point_va: u64,
    pub min_load_va: u64,
    pub file_size: usize,
    pub entropy: f64,
    pub so_name: Option<String>,
    pub build_id_hex: Option<String>,
    pub needed_libraries: Vec<String>,
    pub is_stripped: bool,
    pub segments: Vec<ElfSegment>,
    pub sections: Vec<ElfSection>,
    pub symbols: Vec<ElfSymbol>,
    pub il2cpp_export_count: usize,
    pub warnings: Vec<String>,
}

fn check_cancelled(cancel: &AtomicBool) -> ParseResult<()> {
    if cancel.load(Ordering::Relaxed) {
        Err(ParseError::Cancelled)
    } else {
        Ok(())
    }
}

pub fn estimate_entropy(data: &[u8], max_sample: usize) -> f64 {
    let sample = &data[..data.len().min(max_sample)];
    if sample.is_empty() {
        return 0.0;
    }
    let mut freq = [0usize; 256];
    for &b in sample {
        freq[b as usize] += 1;
    }
    let total = sample.len() as f64;
    freq.iter()
        .filter(|&&c| c > 0)
        .map(|&c| {
            let p = c as f64 / total;
            -p * p.log2()
        })
        .sum()
}

fn machine_name(code: u16) -> &'static str {
    match code {
        3 => "x86 (EM_386)",
        40 => "ARMv7 / ARM32 (EM_ARM)",
        62 => "x86_64 (EM_X86_64)",
        183 => "ARM64 / AArch64 (EM_AARCH64)",
        243 => "RISC-V (EM_RISCV)",
        _ => "Unknown",
    }
}

fn seg_flags(flags: u32) -> String {
    format!(
        "{}{}{}",
        if flags & 4 != 0 { 'R' } else { '-' },
        if flags & 2 != 0 { 'W' } else { '-' },
        if flags & 1 != 0 { 'X' } else { '-' }
    )
}

fn is_il2cpp_relevant(name: &str) -> bool {
    let lower = name.to_ascii_lowercase();
    IL2CPP_MARKERS.iter().any(|m| lower.contains(m))
}

fn va_to_file_offset(va: u64, segments: &[ElfSegment]) -> Option<u64> {
    segments.iter().find_map(|s| {
        if s.raw_type == PT_LOAD && s.file_size > 0 && va >= s.virtual_address {
            let delta = va - s.virtual_address;
            if delta < s.file_size {
                return s.file_offset.checked_add(delta);
            }
        }
        None
    })
}

fn parse_build_id(r: &SafeReader<'_>, sections: &[ElfSection], segments: &[ElfSegment]) -> Option<String> {
    let mut ranges: Vec<(u64, u64)> = sections
        .iter()
        .filter(|s| s.name == ".note.gnu.build-id" || s.raw_type == SHT_NOTE)
        .map(|s| (s.file_offset, s.size))
        .collect();
    if ranges.is_empty() {
        ranges.extend(
            segments
                .iter()
                .filter(|s| s.raw_type == PT_NOTE)
                .map(|s| (s.file_offset, s.file_size)),
        );
    }
    for (offset, size) in ranges {
        if !r.has_range(offset, size) || size < 16 {
            continue;
        }
        let end = offset.saturating_add(size.min(4096));
        let mut cur = offset;
        while cur.saturating_add(12) <= end {
            let namesz = r.u32(cur, "note.namesz").ok()? as u64;
            let descsz = r.u32(cur + 4, "note.descsz").ok()? as u64;
            let ntype = r.u32(cur + 8, "note.type").ok()?;
            let name_start = cur + 12;
            let name_pad = (namesz + 3) & !3;
            let desc_start = name_start.saturating_add(name_pad);
            let desc_pad = (descsz + 3) & !3;
            if namesz > 64 || descsz > 128 || desc_start.saturating_add(descsz) > end {
                break;
            }
            let name = r.read_cstr_bounded(name_start, namesz, 0);
            if name == "GNU" && ntype == 3 && descsz > 0 {
                let bytes = r.slice(desc_start, descsz, "build-id").ok()?;
                return Some(bytes.iter().map(|b| format!("{b:02x}")).collect());
            }
            cur = desc_start.saturating_add(desc_pad);
        }
    }
    None
}

fn parse_dynamic_info(
    r: &SafeReader<'_>,
    is_64: bool,
    segments: &[ElfSegment],
    sections: &[ElfSection],
) -> (Option<String>, Vec<String>) {
    let dyn_seg = match segments.iter().find(|s| s.raw_type == PT_DYNAMIC) {
        Some(s) if r.has_range(s.file_offset, s.file_size) => s,
        _ => return (None, Vec::new()),
    };
    let ent = if is_64 { 16u64 } else { 8u64 };
    let max_entries = (dyn_seg.file_size / ent).min(1024);
    let mut strtab_va = 0u64;
    let mut strtab_sz = 0u64;
    let mut entries = Vec::new();
    for i in 0..max_entries {
        let o = dyn_seg.file_offset + i * ent;
        let (tag, val) = if is_64 {
            match (r.u64(o, "d_tag"), r.u64(o + 8, "d_val")) {
                (Ok(t), Ok(v)) => (t, v),
                _ => break,
            }
        } else {
            match (r.u32(o, "d_tag"), r.u32(o + 4, "d_val")) {
                (Ok(t), Ok(v)) => (t as u64, v as u64),
                _ => break,
            }
        };
        if tag == DT_NULL {
            break;
        }
        match tag {
            DT_STRTAB => strtab_va = val,
            DT_STRSZ => strtab_sz = val,
            DT_NEEDED | DT_SONAME => entries.push((tag, val)),
            _ => {}
        }
    }
    let dynstr_off = if strtab_va != 0 {
        va_to_file_offset(strtab_va, segments)
    } else {
        sections.iter().find(|s| s.name == ".dynstr").map(|s| s.file_offset)
    };
    let dynstr_off = match dynstr_off {
        Some(v) => v,
        None => return (None, Vec::new()),
    };
    let eff_sz = if strtab_sz > 0 {
        strtab_sz
    } else {
        sections.iter().find(|s| s.name == ".dynstr").map(|s| s.size).unwrap_or(0)
    };
    if eff_sz == 0 || !r.has_range(dynstr_off, eff_sz) {
        return (None, Vec::new());
    }
    let mut so_name = None;
    let mut needed = Vec::new();
    for (tag, idx) in entries {
        let v = r.read_cstr_bounded(dynstr_off, eff_sz, idx);
        if !v.is_empty() {
            if tag == DT_SONAME {
                so_name = Some(v);
            } else {
                needed.push(v);
            }
        }
    }
    (so_name, needed)
}

pub fn parse_elf(bytes: &[u8], file_name: &str, cancel: &AtomicBool) -> ParseResult<ElfSummary> {
    check_cancelled(cancel)?;
    if bytes.len() < 52 {
        return Err(ParseError::TruncatedFile {
            needed: 52,
            available: bytes.len(),
        });
    }
    if bytes[..4] != ELF_MAGIC {
        return Err(ParseError::InvalidMagic {
            expected: "7F454C46".into(),
            found: format!(
                "{:02X}{:02X}{:02X}{:02X}",
                bytes[0], bytes[1], bytes[2], bytes[3]
            ),
        });
    }

    let elf_class = bytes[4];
    let elf_data = bytes[5];
    let is_64 = match elf_class {
        1 => false,
        2 => true,
        other => return Err(ParseError::UnsupportedFormat(format!("ELF class {other}"))),
    };
    let little = match elf_data {
        1 => true,
        2 => false,
        other => return Err(ParseError::UnsupportedEndianness(other)),
    };
    if is_64 && bytes.len() < 64 {
        return Err(ParseError::TruncatedFile {
            needed: 64,
            available: bytes.len(),
        });
    }

    let r = SafeReader::new(bytes, little);
    let elf_type = r.u16(16, "e_type")?;
    let machine = r.u16(18, "e_machine")?;
    let (entry, ph_off, sh_off, ph_ent, ph_num, sh_ent, sh_num, sh_str_ndx) = if is_64 {
        (
            r.u64(24, "e_entry")?,
            r.u64(32, "e_phoff")?,
            r.u64(40, "e_shoff")?,
            r.u16(54, "e_phentsize")?,
            r.u16(56, "e_phnum")?,
            r.u16(58, "e_shentsize")?,
            r.u16(60, "e_shnum")?,
            r.u16(62, "e_shstrndx")?,
        )
    } else {
        (
            r.u32(24, "e_entry")? as u64,
            r.u32(28, "e_phoff")? as u64,
            r.u32(32, "e_shoff")? as u64,
            r.u16(42, "e_phentsize")?,
            r.u16(44, "e_phnum")?,
            r.u16(46, "e_shentsize")?,
            r.u16(48, "e_shnum")?,
            r.u16(50, "e_shstrndx")?,
        )
    };

    let mut warnings = Vec::new();
    let mut segments = Vec::new();
    let min_ph = if is_64 { 56u64 } else { 32u64 };
    if ph_off > 0 && ph_ent as u64 >= min_ph {
        for i in 0..(ph_num as usize).min(256) {
            check_cancelled(cancel)?;
            let off = ph_off.saturating_add(i as u64 * ph_ent as u64);
            if !r.has_range(off, min_ph) {
                warnings.push(format!("Program header table truncated at segment {i}."));
                break;
            }
            let seg = if is_64 {
                ElfSegment {
                    index: i,
                    raw_type: r.u32(off, "p_type")?,
                    flags: seg_flags(r.u32(off + 4, "p_flags")?),
                    file_offset: r.u64(off + 8, "p_offset")?,
                    virtual_address: r.u64(off + 16, "p_vaddr")?,
                    file_size: r.u64(off + 32, "p_filesz")?,
                    mem_size: r.u64(off + 40, "p_memsz")?,
                    align: r.u64(off + 48, "p_align")?,
                }
            } else {
                ElfSegment {
                    index: i,
                    raw_type: r.u32(off, "p_type")?,
                    file_offset: r.u32(off + 4, "p_offset")? as u64,
                    virtual_address: r.u32(off + 8, "p_vaddr")? as u64,
                    file_size: r.u32(off + 16, "p_filesz")? as u64,
                    mem_size: r.u32(off + 20, "p_memsz")? as u64,
                    flags: seg_flags(r.u32(off + 24, "p_flags")?),
                    align: r.u32(off + 28, "p_align")? as u64,
                }
            };
            segments.push(seg);
        }
    }

    let min_load_va = segments
        .iter()
        .filter(|s| s.raw_type == PT_LOAD)
        .map(|s| s.virtual_address)
        .min()
        .unwrap_or(0);

    let mut raw_sections = Vec::new();
    let min_sh = if is_64 { 64u64 } else { 40u64 };
    if sh_off > 0 && sh_ent as u64 >= min_sh {
        for i in 0..(sh_num as usize).min(512) {
            check_cancelled(cancel)?;
            let off = sh_off.saturating_add(i as u64 * sh_ent as u64);
            if !r.has_range(off, min_sh) {
                warnings.push(format!("Section header table truncated at section {i}."));
                break;
            }
            let tup = if is_64 {
                (
                    r.u32(off, "sh_name")?,
                    r.u32(off + 4, "sh_type")?,
                    r.u64(off + 16, "sh_addr")?,
                    r.u64(off + 24, "sh_offset")?,
                    r.u64(off + 32, "sh_size")?,
                    r.u32(off + 40, "sh_link")?,
                    r.u64(off + 56, "sh_entsize")?,
                )
            } else {
                (
                    r.u32(off, "sh_name")?,
                    r.u32(off + 4, "sh_type")?,
                    r.u32(off + 12, "sh_addr")? as u64,
                    r.u32(off + 16, "sh_offset")? as u64,
                    r.u32(off + 20, "sh_size")? as u64,
                    r.u32(off + 24, "sh_link")?,
                    r.u32(off + 36, "sh_entsize")? as u64,
                )
            };
            raw_sections.push((i, tup));
        }
    }

    let shstrtab = raw_sections.get(sh_str_ndx as usize).map(|x| x.1);
    let sections: Vec<ElfSection> = raw_sections
        .iter()
        .map(|&(idx, (name_off, raw_type, addr, offset, size, link, entsize))| {
            let name = match shstrtab {
                Some((_, SHT_STRTAB, _, st_off, st_sz, _, _)) => {
                    r.read_cstr_bounded(st_off, st_sz, name_off as u64)
                }
                _ => String::new(),
            };
            ElfSection {
                index: idx,
                name,
                raw_type,
                virtual_address: addr,
                file_offset: offset,
                size,
                link,
                entry_size: entsize,
            }
        })
        .collect();

    let build_id_hex = parse_build_id(&r, &sections, &segments);
    let (so_name, needed_libraries) = parse_dynamic_info(&r, is_64, &segments, &sections);

    let mut has_symtab = false;
    let mut symbols = Vec::new();
    for sec in &sections {
        if sec.raw_type != SHT_SYMTAB && sec.raw_type != SHT_DYNSYM {
            continue;
        }
        if sec.raw_type == SHT_SYMTAB {
            has_symtab = true;
        }
        let str_sec = match sections.get(sec.link as usize) {
            Some(s) if s.raw_type == SHT_STRTAB => s,
            _ => continue,
        };
        let min_sym = if is_64 { 24u64 } else { 16u64 };
        let ent = sec.entry_size.max(min_sym);
        if !r.has_range(sec.file_offset, sec.size) {
            continue;
        }
        let count = (sec.size / ent).min(5000);
        let source = if sec.raw_type == SHT_SYMTAB { ".symtab" } else { ".dynsym" };
        for i in 0..count {
            if i % 250 == 0 {
                check_cancelled(cancel)?;
            }
            let off = sec.file_offset + i * ent;
            let (name_off, st_val, st_size) = if is_64 {
                (
                    r.u32(off, "st_name")?,
                    r.u64(off + 8, "st_value")?,
                    r.u64(off + 16, "st_size")?,
                )
            } else {
                (
                    r.u32(off, "st_name")?,
                    r.u32(off + 4, "st_value")? as u64,
                    r.u32(off + 8, "st_size")? as u64,
                )
            };
            let name = r.read_cstr_bounded(str_sec.file_offset, str_sec.size, name_off as u64);
            if name.is_empty() {
                continue;
            }
            let va = if st_val != 0 { Some(st_val) } else { None };
            let rva = va.and_then(|v| v.checked_sub(min_load_va));
            let file_offset = va.and_then(|v| va_to_file_offset(v, &segments));
            let relevant = is_il2cpp_relevant(&name);
            symbols.push(ElfSymbol {
                name,
                table_source: source.to_string(),
                virtual_address: va,
                rva,
                file_offset,
                size: st_size,
                is_il2cpp_relevant: relevant,
            });
        }
    }

    let entropy = estimate_entropy(bytes, 65536);
    if entropy > 7.6 {
        warnings.push(format!(
            "High binary entropy ({entropy:.2} bits/byte). Binary may be packed or encrypted."
        ));
    }
    if !has_symtab {
        warnings.push("Full symbol table (.symtab) is stripped.".to_string());
    }
    let il2cpp_export_count = symbols.iter().filter(|s| s.is_il2cpp_relevant).count();

    Ok(ElfSummary {
        file_name: file_name.to_string(),
        elf_class,
        little_endian: little,
        elf_type,
        machine,
        machine_name: machine_name(machine).to_string(),
        entry_point_va: entry,
        min_load_va,
        file_size: bytes.len(),
        entropy,
        so_name,
        build_id_hex,
        needed_libraries,
        is_stripped: !has_symtab,
        segments,
        sections,
        symbols,
        il2cpp_export_count,
        warnings,
    })
}
