#![deny(warnings)]
#![forbid(unsafe_code)]

use std::fmt::Write as _;

struct VersionSpec {
    version: u8,
    size: usize,
    total_codewords: usize,
    ec_per_block: usize,
    num_blocks: usize,
    alignments: &'static [usize],
}

const VERSION_SPECS: &[VersionSpec] = &[
    VersionSpec { version: 1, size: 21, total_codewords: 26, ec_per_block: 7, num_blocks: 1, alignments: &[] },
    VersionSpec { version: 2, size: 25, total_codewords: 44, ec_per_block: 10, num_blocks: 1, alignments: &[6, 18] },
    VersionSpec { version: 3, size: 29, total_codewords: 70, ec_per_block: 15, num_blocks: 1, alignments: &[6, 22] },
    VersionSpec { version: 4, size: 33, total_codewords: 100, ec_per_block: 20, num_blocks: 1, alignments: &[6, 26] },
    VersionSpec { version: 5, size: 37, total_codewords: 134, ec_per_block: 26, num_blocks: 1, alignments: &[6, 30] },
    VersionSpec { version: 6, size: 41, total_codewords: 172, ec_per_block: 18, num_blocks: 2, alignments: &[6, 34] },
    VersionSpec { version: 7, size: 45, total_codewords: 196, ec_per_block: 20, num_blocks: 2, alignments: &[6, 22, 38] },
    VersionSpec { version: 8, size: 49, total_codewords: 242, ec_per_block: 24, num_blocks: 2, alignments: &[6, 24, 42] },
    VersionSpec { version: 9, size: 53, total_codewords: 292, ec_per_block: 30, num_blocks: 2, alignments: &[6, 26, 46] },
    VersionSpec { version: 10, size: 57, total_codewords: 346, ec_per_block: 18, num_blocks: 4, alignments: &[6, 28, 50] },
];

/// Pure-Rust ISO/IEC 18004 QR Code (Model 2, Byte Mode, ECC-L, Versions 1..10) encoder.
pub struct QrCodeGenerator;

impl QrCodeGenerator {
    #[must_use]
    pub fn encode_matrix(text: &str) -> Option<Vec<Vec<bool>>> {
        let raw_all = text.as_bytes();
        let raw_bytes = if raw_all.len() > 268 {
            &raw_all[..268]
        } else {
            raw_all
        };

        let spec = VERSION_SPECS.iter().find(|s| {
            let data_cap = s.total_codewords - s.ec_per_block * s.num_blocks;
            let char_bits = if s.version < 10 { 8 } else { 16 };
            let needed_bits = 4 + char_bits + raw_bytes.len() * 8;
            needed_bits <= data_cap * 8
        })?;

        let data_cap = spec.total_codewords - spec.ec_per_block * spec.num_blocks;
        let total_data_bits = data_cap * 8;
        let mut bits = Vec::with_capacity(total_data_bits);

        let push_bits = |buf: &mut Vec<u8>, val: usize, count: usize| {
            for shift in (0..count).rev() {
                buf.push(((val >> shift) & 1) as u8);
            }
        };

        push_bits(&mut bits, 0x4, 4);
        push_bits(&mut bits, raw_bytes.len(), if spec.version < 10 { 8 } else { 16 });
        for &b in raw_bytes {
            push_bits(&mut bits, usize::from(b), 8);
        }

        let term = (total_data_bits - bits.len()).min(4);
        bits.resize(bits.len() + term, 0);
        while bits.len() % 8 != 0 {
            bits.push(0);
        }

        let pad_bytes = [0xEC_usize, 0x11_usize];
        let mut pad_idx = 0;
        while bits.len() < total_data_bits {
            push_bits(&mut bits, pad_bytes[pad_idx & 1], 8);
            pad_idx += 1;
        }

        let mut data_bytes = Vec::with_capacity(data_cap);
        for chunk in bits.chunks_exact(8) {
            let byte = (chunk[0] << 7)
                | (chunk[1] << 6)
                | (chunk[2] << 5)
                | (chunk[3] << 4)
                | (chunk[4] << 3)
                | (chunk[5] << 2)
                | (chunk[6] << 1)
                | chunk[7];
            data_bytes.push(byte);
        }

        let (gf_exp, gf_log) = build_gf_tables();
        let short_len = data_cap / spec.num_blocks;
        let long_count = data_cap % spec.num_blocks;
        let short_count = spec.num_blocks - long_count;

        let mut data_blocks = Vec::with_capacity(spec.num_blocks);
        let mut ec_blocks = Vec::with_capacity(spec.num_blocks);
        let mut offset = 0;
        for b in 0..spec.num_blocks {
            let len = short_len + usize::from(b >= short_count);
            let slice = &data_bytes[offset..offset + len];
            offset += len;
            data_blocks.push(slice.to_vec());
            ec_blocks.push(rs_remainder(slice, spec.ec_per_block, &gf_exp, &gf_log));
        }

        let mut final_codewords = Vec::with_capacity(spec.total_codewords);
        let max_data_len = short_len + usize::from(long_count > 0);
        for i in 0..max_data_len {
            for blk in &data_blocks {
                if i < blk.len() {
                    final_codewords.push(blk[i]);
                }
            }
        }
        for i in 0..spec.ec_per_block {
            for ec in &ec_blocks {
                final_codewords.push(ec[i]);
            }
        }

        let size = spec.size;
        let mut modules = vec![vec![false; size]; size];
        let mut is_func = vec![vec![false; size]; size];

        let set_func = |mods: &mut [Vec<bool>], func: &mut [Vec<bool>], r: isize, c: isize, dark: bool| {
            if r >= 0 && c >= 0 {
                let ru = r as usize;
                let cu = c as usize;
                if ru < size && cu < size {
                    mods[ru][cu] = dark;
                    func[ru][cu] = true;
                }
            }
        };

        for (r0, c0) in [(0_isize, 0_isize), (0, (size - 7) as isize), ((size - 7) as isize, 0)] {
            for dr in -1..=7 {
                for dc in -1..=7 {
                    let dark = (0..=6).contains(&dr)
                        && (0..=6).contains(&dc)
                        && (dr == 0
                            || dr == 6
                            || dc == 0
                            || dc == 6
                            || ((2..=4).contains(&dr) && (2..=4).contains(&dc)));
                    set_func(&mut modules, &mut is_func, r0 + dr, c0 + dc, dark);
                }
            }
        }

        for i in 8..(size - 8) {
            let dark = (i & 1) == 0;
            set_func(&mut modules, &mut is_func, 6, i as isize, dark);
            set_func(&mut modules, &mut is_func, i as isize, 6, dark);
        }

        for &ar in spec.alignments {
            for &ac in spec.alignments {
                if is_func[ar][ac] {
                    continue;
                }
                for dr in -2_isize..=2 {
                    for dc in -2_isize..=2 {
                        let dist = dr.abs().max(dc.abs());
                        set_func(
                            &mut modules,
                            &mut is_func,
                            ar as isize + dr,
                            ac as isize + dc,
                            dist != 1,
                        );
                    }
                }
            }
        }

        for i in 0..=8 {
            is_func[8][i] = true;
            is_func[i][8] = true;
        }
        for i in (size - 8)..size {
            is_func[8][i] = true;
            is_func[i][8] = true;
        }
        set_func(&mut modules, &mut is_func, (size - 8) as isize, 8, true);

        if spec.version >= 7 {
            let mut v_bits: u32 = u32::from(spec.version) << 12;
            let mut rem = v_bits;
            for i in (12..=17).rev() {
                if ((rem >> i) & 1) != 0 {
                    rem ^= 0x1F25 << (i - 12);
                }
            }
            v_bits |= rem;
            for i in 0..18 {
                let bit = ((v_bits >> i) & 1) != 0;
                let a = (size - 11 + (i % 3)) as isize;
                let b = (i / 3) as isize;
                set_func(&mut modules, &mut is_func, a, b, bit);
                set_func(&mut modules, &mut is_func, b, a, bit);
            }
        }

        let total_stream_bits = final_codewords.len() * 8;
        let mut bit_idx = 0_usize;
        let mut col = (size - 1) as isize;
        let mut upward = true;

        while col > 0 {
            if col == 6 {
                col -= 1;
            }
            for step in 0..size {
                let r = if upward { size - 1 - step } else { step };
                for dc in 0..=1_isize {
                    let c = (col - dc) as usize;
                    if !is_func[r][c] {
                        let dark = if bit_idx < total_stream_bits {
                            let cw = final_codewords[bit_idx >> 3];
                            let shift = 7 - (bit_idx & 7);
                            bit_idx += 1;
                            ((cw >> shift) & 1) != 0
                        } else {
                            false
                        };
                        modules[r][c] = dark ^ (((r + c) & 1) == 0);
                    }
                }
            }
            upward = !upward;
            col -= 2;
        }

        let fmt: u16 = 0x77C4;
        let fmt_rows = [8, 8, 8, 8, 8, 8, 8, 8, 7, 5, 4, 3, 2, 1, 0];
        let fmt_cols = [0, 1, 2, 3, 4, 5, 7, 8, 8, 8, 8, 8, 8, 8, 8];
        for i in 0..15 {
            let bit = ((fmt >> (14 - i)) & 1) != 0;
            modules[fmt_rows[i]][fmt_cols[i]] = bit;
            if i < 8 {
                modules[size - 1 - i][8] = bit;
            } else {
                modules[8][size - 15 + i] = bit;
            }
        }

        Some(modules)
    }

    /// Generates an ultra-compact crisp SVG string with a single combined `<path>` element.
    #[must_use]
    pub fn encode_svg(text: &str, quiet_zone: usize) -> Option<String> {
        let matrix = Self::encode_matrix(text)?;
        let n = matrix.len();
        let total = n + quiet_zone * 2;
        let mut path = String::with_capacity(n * n * 4);
        for (r, row) in matrix.iter().enumerate() {
            for (c, &dark) in row.iter().enumerate() {
                if dark {
                    let x = c + quiet_zone;
                    let y = r + quiet_zone;
                    let _ = write!(path, "M{x} {y}h1v1h-1z");
                }
            }
        }
        Some(format!(
            r##"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {total} {total}" shape-rendering="crispEdges"><rect width="100%" height="100%" fill="#ffffff"/><path d="{path}" fill="#000000"/></svg>"##
        ))
    }
}

fn build_gf_tables() -> ([u8; 512], [u8; 256]) {
    let mut exp = [0_u8; 512];
    let mut log = [0_u8; 256];
    let mut x = 1_u16;
    for i in 0..255 {
        exp[i] = x as u8;
        log[x as usize] = i as u8;
        x <<= 1;
        if (x & 0x100) != 0 {
            x ^= 0x11D;
        }
    }
    for i in 255..512 {
        exp[i] = exp[i - 255];
    }
    (exp, log)
}

fn gf_mul(a: u8, b: u8, exp: &[u8; 512], log: &[u8; 256]) -> u8 {
    if a == 0 || b == 0 {
        return 0;
    }
    exp[usize::from(log[usize::from(a)]) + usize::from(log[usize::from(b)])]
}

fn rs_generator(degree: usize, exp: &[u8; 512], log: &[u8; 256]) -> Vec<u8> {
    let mut poly = vec![1_u8];
    for i in 0..degree {
        let mut next = vec![0_u8; poly.len() + 1];
        let root = exp[i];
        for (j, &coeff) in poly.iter().enumerate() {
            next[j] ^= coeff;
            next[j + 1] ^= gf_mul(coeff, root, exp, log);
        }
        poly = next;
    }
    poly
}

fn rs_remainder(data: &[u8], ec_len: usize, exp: &[u8; 512], log: &[u8; 256]) -> Vec<u8> {
    let gen = rs_generator(ec_len, exp, log);
    let mut rem = vec![0_u8; ec_len];
    for &b in data {
        let factor = b ^ rem[0];
        rem.copy_within(1..ec_len, 0);
        rem[ec_len - 1] = 0;
        if factor != 0 {
            for j in 0..ec_len {
                rem[j] ^= gf_mul(gen[j + 1], factor, exp, log);
            }
        }
    }
    rem
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn generates_valid_version_1_matrix_and_svg() {
        let matrix = QrCodeGenerator::encode_matrix("https://velo.app").expect("qr matrix");
        assert_eq!(matrix.len(), 21);
        assert!(matrix[0][0]);
        let svg = QrCodeGenerator::encode_svg("https://velo.app", 4).expect("qr svg");
        assert!(svg.contains("<svg"));
        assert!(svg.contains("viewBox=\"0 0 29 29\""));
    }
}
