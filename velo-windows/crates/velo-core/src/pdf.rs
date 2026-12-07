#![deny(warnings)]
#![forbid(unsafe_code)]

use std::collections::BTreeSet;

/// Parses user page-selection specs ("all", "current", or "range" like "1-3, 5, 8-10")
/// into sorted 1-based page numbers clamped safely within `1..=page_count`.
#[must_use]
pub fn parse_page_selection_range(
    mode: &str,
    custom_range: &str,
    current_page_one_based: usize,
    page_count: usize,
) -> Vec<usize> {
    if page_count == 0 {
        return Vec::new();
    }
    match mode.trim().to_ascii_lowercase().as_str() {
        "current" => vec![current_page_one_based.clamp(1, page_count)],
        "range" => {
            let mut selected = BTreeSet::new();
            for raw_token in custom_range.split([',', ';', ' ']) {
                let token = raw_token.trim();
                if token.is_empty() {
                    continue;
                }
                if let Some((left, right)) = token.split_once('-') {
                    if let (Ok(start), Ok(end)) = (left.trim().parse::<usize>(), right.trim().parse::<usize>()) {
                        let lo = start.min(end).clamp(1, page_count);
                        let hi = start.max(end).clamp(1, page_count);
                        for p in lo..=hi {
                            selected.insert(p);
                        }
                    }
                } else if let Ok(p) = token.parse::<usize>() {
                    if (1..=page_count).contains(&p) {
                        selected.insert(p);
                    }
                }
            }
            if selected.is_empty() {
                (1..=page_count).collect()
            } else {
                selected.into_iter().collect()
            }
        }
        _ => (1..=page_count).collect(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_mixed_ranges_and_deduplicates() {
        assert_eq!(
            parse_page_selection_range("range", "1-3, 2, 5, 9-7", 1, 10),
            vec![1, 2, 3, 5, 7, 8, 9]
        );
        assert_eq!(parse_page_selection_range("current", "", 4, 10), vec![4]);
        assert_eq!(parse_page_selection_range("all", "", 1, 3), vec![1, 2, 3]);
    }
}
