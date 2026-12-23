use thiserror::Error;

/// Structured, memory-safe error type for all ELF and IL2CPP metadata parsing operations.
#[derive(Debug, Error, Clone, PartialEq, Eq)]
pub enum ParseError {
    #[error("Invalid file magic: expected {expected}, found {found}")]
    InvalidMagic { expected: String, found: String },

    #[error("Unsupported endianness encoding: {0}")]
    UnsupportedEndianness(u8),

    #[error("File is truncated: need {needed} bytes, available {available} bytes")]
    TruncatedFile { needed: usize, available: usize },

    #[error("Unsupported format: {0}")]
    UnsupportedFormat(String),

    #[error("Unsupported IL2CPP metadata version: {0}")]
    UnsupportedVersion(i32),

    #[error("Out-of-bounds read in {label}: offset={offset:#x}, length={length}, file_size={file_size}")]
    OutOfBounds {
        label: String,
        offset: u64,
        length: u64,
        file_size: usize,
    },

    #[error("Analysis cancelled by caller")]
    Cancelled,
}

pub type ParseResult<T> = Result<T, ParseError>;

/// Bounds-checked binary slice reader with endianness control.
pub struct SafeReader<'a> {
    data: &'a [u8],
    pub little_endian: bool,
}

impl<'a> SafeReader<'a> {
    pub fn new(data: &'a [u8], little_endian: bool) -> Self {
        Self { data, little_endian }
    }

    pub fn len(&self) -> usize {
        self.data.len()
    }

    pub fn has_range(&self, offset: u64, length: u64) -> bool {
        let end = match offset.checked_add(length) {
            Some(v) => v,
            None => return false,
        };
        end <= self.data.len() as u64
    }

    pub fn slice(&self, offset: u64, length: u64, label: &str) -> ParseResult<&'a [u8]> {
        if !self.has_range(offset, length) {
            return Err(ParseError::OutOfBounds {
                label: label.to_string(),
                offset,
                length,
                file_size: self.data.len(),
            });
        }
        let start = offset as usize;
        let end = start + length as usize;
        Ok(&self.data[start..end])
    }

    pub fn u8(&self, offset: u64, label: &str) -> ParseResult<u8> {
        Ok(self.slice(offset, 1, label)?[0])
    }

    pub fn u16(&self, offset: u64, label: &str) -> ParseResult<u16> {
        let b: [u8; 2] = self.slice(offset, 2, label)?.try_into().unwrap();
        Ok(if self.little_endian {
            u16::from_le_bytes(b)
        } else {
            u16::from_be_bytes(b)
        })
    }

    pub fn u32(&self, offset: u64, label: &str) -> ParseResult<u32> {
        let b: [u8; 4] = self.slice(offset, 4, label)?.try_into().unwrap();
        Ok(if self.little_endian {
            u32::from_le_bytes(b)
        } else {
            u32::from_be_bytes(b)
        })
    }

    pub fn i32(&self, offset: u64, label: &str) -> ParseResult<i32> {
        Ok(self.u32(offset, label)? as i32)
    }

    pub fn u64(&self, offset: u64, label: &str) -> ParseResult<u64> {
        let b: [u8; 8] = self.slice(offset, 8, label)?.try_into().unwrap();
        Ok(if self.little_endian {
            u64::from_le_bytes(b)
        } else {
            u64::from_be_bytes(b)
        })
    }

    pub fn read_cstr_bounded(&self, table_offset: u64, table_size: u64, rel_index: u64) -> String {
        if rel_index >= table_size || !self.has_range(table_offset, table_size) {
            return String::new();
        }
        let start = (table_offset + rel_index) as usize;
        let bound = (table_offset + table_size).min(self.data.len() as u64) as usize;
        let end = self.data[start..bound]
            .iter()
            .position(|&b| b == 0)
            .map(|p| start + p)
            .unwrap_or(bound);
        String::from_utf8_lossy(&self.data[start..end]).into_owned()
    }
}
