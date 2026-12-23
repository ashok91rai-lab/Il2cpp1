use serde::Serialize;
use std::sync::atomic::{AtomicBool, Ordering};

use crate::elf::estimate_entropy;
use crate::error::{ParseError, ParseResult, SafeReader};

pub const MAGIC_LE: u32 = 0xFAB1_1BAF;
pub const MAGIC_BE: u32 = 0xAF1B_B1FA;
const HEADER_SIZE: usize = 256;

#[derive(Debug, Clone, Serialize)]
pub struct TableRange {
    pub name: String,
    pub offset: u64,
    pub size: u64,
    pub in_bounds: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct MetadataSummary {
    pub file_name: String,
    pub sanity_hex: String,
    pub version: i32,
    pub fully_supported_version: bool,
    pub file_size: usize,
    pub entropy: f64,
    pub tables: Vec<TableRange>,
    pub image_names: Vec<String>,
    pub type_count: usize,
    pub method_count: usize,
    pub field_count: usize,
    pub property_count: usize,
    pub event_count: usize,
    pub assembly_count: usize,
    pub field_default_value_count: usize,
    pub generic_container_count: usize,
    pub string_literal_count: usize,
    pub warnings: Vec<String>,
}

const TABLE_NAMES: [&str; 31] = [
    "stringLiteral",
    "stringLiteralData",
    "string",
    "events",
    "properties",
    "methods",
    "parameterDefaultValues",
    "fieldDefaultValues",
    "fieldAndParameterDefaultValueData",
    "fieldMarshaledSizes",
    "parameters",
    "fields",
    "genericParameters",
    "genericParameterConstraints",
    "genericContainers",
    "nestedTypes",
    "interfaces",
    "vtableMethods",
    "interfaceOffsets",
    "typeDefinitions",
    "images",
    "assemblies",
    "fieldRefs",
    "referencedAssemblies",
    "attributeData",
    "attributeDataRange",
    "unresolvedVirtualCallParameterTypes",
    "unresolvedVirtualCallParameterRanges",
    "windowsRuntimeTypeNames",
    "windowsRuntimeStrings",
    "exportedTypeDefinitions",
];

pub fn parse_metadata(
    bytes: &[u8],
    file_name: &str,
    cancel: &AtomicBool,
) -> ParseResult<MetadataSummary> {
    if cancel.load(Ordering::Relaxed) {
        return Err(ParseError::Cancelled);
    }
    if bytes.len() < 8 {
        return Err(ParseError::TruncatedFile {
            needed: 8,
            available: bytes.len(),
        });
    }
    let r = SafeReader::new(bytes, true);
    let magic = r.u32(0, "sanity")?;
    if magic == MAGIC_BE {
        return Err(ParseError::UnsupportedEndianness(1));
    }
    if magic != MAGIC_LE {
        return Err(ParseError::InvalidMagic {
            expected: format!("0x{MAGIC_LE:08X}"),
            found: format!("0x{magic:08X}"),
        });
    }
    let version = r.i32(4, "version")?;
    if !(16..=64).contains(&version) {
        return Err(ParseError::UnsupportedVersion(version));
    }
    if bytes.len() < HEADER_SIZE {
        return Err(ParseError::TruncatedFile {
            needed: HEADER_SIZE,
            available: bytes.len(),
        });
    }

    let mut tables = Vec::with_capacity(TABLE_NAMES.len());
    let mut warnings = Vec::new();
    for (idx, name) in TABLE_NAMES.iter().enumerate() {
        let base = 8 + (idx as u64) * 8;
        let offset = r.u32(base, name)? as u64;
        let size = r.u32(base + 4, name)? as u64;
        let in_bounds = r.has_range(offset, size);
        if !in_bounds {
            warnings.push(format!("Table '{name}' exceeds file bounds."));
        }
        let label = if version < 29 && idx == 24 {
            "attributesInfo"
        } else if version < 29 && idx == 25 {
            "attributeTypes"
        } else {
            *name
        };
        tables.push(TableRange {
            name: label.to_string(),
            offset,
            size,
            in_bounds,
        });
    }

    let find = |n: &str| tables.iter().find(|t| t.name == n && t.in_bounds);
    let entropy = estimate_entropy(bytes, 65536);
    if entropy > 7.6 {
        warnings.push(format!(
            "High metadata entropy ({entropy:.2} bits/byte). Payload may be encrypted or compressed."
        ));
    }
    let fully_supported = matches!(version, 24 | 27 | 29 | 31);
    if !fully_supported {
        warnings.push(format!(
            "Header validated only; full decoding targets v24, v27, v29, and v31 (found v{version})."
        ));
    }

    let mut image_names = Vec::new();
    if let (Some(img_tbl), Some(str_tbl)) = (find("images"), find("string")) {
        let stride = if img_tbl.size % 40 == 0 { 40u64 } else { 32u64 };
        let count = img_tbl.size / stride;
        for i in 0..count {
            let name_idx = r.i32(img_tbl.offset + i * stride, "image.nameIndex")?;
            if name_idx >= 0 {
                image_names.push(r.read_cstr_bounded(str_tbl.offset, str_tbl.size, name_idx as u64));
            }
        }
    }

    let type_count = find("typeDefinitions").map(|t| (t.size / 88) as usize).unwrap_or(0);
    let method_stride = if version >= 31 { 36 } else { 32 };
    let method_count = find("methods").map(|t| (t.size / method_stride) as usize).unwrap_or(0);
    let field_count = find("fields").map(|t| (t.size / 12) as usize).unwrap_or(0);
    let property_count = find("properties").map(|t| (t.size / 20) as usize).unwrap_or(0);
    let event_count = find("events").map(|t| (t.size / 24) as usize).unwrap_or(0);
    let assembly_count = find("assemblies").map(|t| (t.size / 64) as usize).unwrap_or(0);
    let field_default_value_count = find("fieldDefaultValues").map(|t| (t.size / 12) as usize).unwrap_or(0);
    let generic_container_count = find("genericContainers").map(|t| (t.size / 16) as usize).unwrap_or(0);
    let string_literal_count = find("stringLiteral").map(|t| (t.size / 8) as usize).unwrap_or(0);

    Ok(MetadataSummary {
        file_name: file_name.to_string(),
        sanity_hex: format!("0x{magic:08X}"),
        version,
        fully_supported_version: fully_supported,
        file_size: bytes.len(),
        entropy,
        tables,
        image_names,
        type_count,
        method_count,
        field_count,
        property_count,
        event_count,
        assembly_count,
        field_default_value_count,
        generic_container_count,
        string_literal_count,
        warnings,
    })
}
