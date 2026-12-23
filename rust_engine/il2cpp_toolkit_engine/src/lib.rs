pub mod elf;
pub mod error;
pub mod jni_bridge;
pub mod metadata;

use std::sync::atomic::AtomicBool;

pub static CANCEL_FLAG: AtomicBool = AtomicBool::new(false);

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::AtomicBool;

    #[test]
    fn rejects_invalid_elf_magic() {
        let cancel = AtomicBool::new(false);
        let data = vec![0u8; 64];
        let err = elf::parse_elf(&data, "bad.so", &cancel).unwrap_err();
        assert!(matches!(err, error::ParseError::InvalidMagic { .. }));
    }

    #[test]
    fn rejects_truncated_elf() {
        let cancel = AtomicBool::new(false);
        let data = vec![0x7F, b'E', b'L', b'F', 2, 1];
        let err = elf::parse_elf(&data, "tiny.so", &cancel).unwrap_err();
        assert!(matches!(err, error::ParseError::TruncatedFile { .. }));
    }

    #[test]
    fn parses_minimal_valid_elf64_header() {
        let cancel = AtomicBool::new(false);
        let mut buf = vec![0u8; 64];
        buf[0..4].copy_from_slice(&[0x7F, b'E', b'L', b'F']);
        buf[4] = 2; // ELF64
        buf[5] = 1; // Little endian
        buf[16..18].copy_from_slice(&3u16.to_le_bytes()); // ET_DYN
        buf[18..20].copy_from_slice(&183u16.to_le_bytes()); // EM_AARCH64
        let summary = elf::parse_elf(&buf, "libil2cpp.so", &cancel).unwrap();
        assert_eq!(summary.elf_class, 64);
        assert_eq!(summary.machine, 183);
        assert!(summary.is_stripped);
    }

    #[test]
    fn parses_minimal_valid_elf32_armv7_header() {
        let cancel = AtomicBool::new(false);
        let mut buf = vec![0u8; 52];
        buf[0..4].copy_from_slice(&[0x7F, b'E', b'L', b'F']);
        buf[4] = 1; // ELF32
        buf[5] = 1; // Little endian
        buf[16..18].copy_from_slice(&3u16.to_le_bytes()); // ET_DYN
        buf[18..20].copy_from_slice(&40u16.to_le_bytes()); // EM_ARM
        let summary = elf::parse_elf(&buf, "libil2cpp_v7.so", &cancel).unwrap();
        assert_eq!(summary.elf_class, 32);
        assert_eq!(summary.machine, 40);
        assert!(summary.is_stripped);
    }

    #[test]
    fn handles_truncated_program_header_gracefully() {
        let cancel = AtomicBool::new(false);
        let mut buf = vec![0u8; 64];
        buf[0..4].copy_from_slice(&[0x7F, b'E', b'L', b'F']);
        buf[4] = 2;
        buf[5] = 1;
        buf[16..18].copy_from_slice(&3u16.to_le_bytes());
        buf[18..20].copy_from_slice(&183u16.to_le_bytes());
        buf[32..40].copy_from_slice(&64u64.to_le_bytes()); // e_phoff right at EOF
        buf[54..56].copy_from_slice(&56u16.to_le_bytes()); // e_phentsize
        buf[56..58].copy_from_slice(&2u16.to_le_bytes()); // e_phnum
        let summary = elf::parse_elf(&buf, "trunc_ph.so", &cancel).unwrap();
        assert!(summary.segments.is_empty());
        assert!(!summary.warnings.is_empty());
    }

    #[test]
    fn rejects_invalid_and_big_endian_metadata() {
        let cancel = AtomicBool::new(false);
        let data = vec![0u8; 256];
        let err = metadata::parse_metadata(&data, "bad.dat", &cancel).unwrap_err();
        assert!(matches!(err, error::ParseError::InvalidMagic { .. }));

        let mut be = vec![0u8; 256];
        be[0..4].copy_from_slice(&metadata::MAGIC_BE.to_le_bytes());
        be[4..8].copy_from_slice(&29i32.to_le_bytes());
        let err2 = metadata::parse_metadata(&be, "be.dat", &cancel).unwrap_err();
        assert!(matches!(err2, error::ParseError::UnsupportedEndianness(_)));
    }

    #[test]
    fn flags_out_of_bounds_metadata_table() {
        let cancel = AtomicBool::new(false);
        let mut buf = vec![0u8; 256];
        buf[0..4].copy_from_slice(&metadata::MAGIC_LE.to_le_bytes());
        buf[4..8].copy_from_slice(&29i32.to_le_bytes());
        buf[8..12].copy_from_slice(&0x7000_0000u32.to_le_bytes());
        buf[12..16].copy_from_slice(&100u32.to_le_bytes());
        let res = metadata::parse_metadata(&buf, "corrupt.dat", &cancel).unwrap();
        assert!(!res.warnings.is_empty());
        assert!(!res.tables[0].in_bounds);
    }

    #[test]
    fn honors_cooperative_cancellation() {
        let cancel = AtomicBool::new(true);
        let buf = vec![0u8; 256];
        assert!(matches!(
            elf::parse_elf(&buf, "lib.so", &cancel),
            Err(error::ParseError::Cancelled)
        ));
        assert!(matches!(
            metadata::parse_metadata(&buf, "meta.dat", &cancel),
            Err(error::ParseError::Cancelled)
        ));
    }
}
