//! Minecraft Java 版 `_minecraft._tcp.<host>` DNS SRV 记录解析（通过 DoH JSON）。

use serde_json::Value;

pub(crate) async fn resolve_srv(endpoints: &[&str], host: &str) -> Option<(String, u16)> {
    let srv_name = format!("_minecraft._tcp.{host}");
    let client = crate::util::http_client().await;
    for base in endpoints {
        let url = format!("{base}?name={}&type=SRV", urlencoding::encode(&srv_name));
        let resp = match client
            .get(&url)
            .header("accept", "application/dns-json")
            .send()
            .await
        {
            Ok(r) => r,
            Err(_) => continue,
        };
        if !resp.status().is_success() {
            continue;
        }
        let body: Value = match resp.json().await {
            Ok(v) => v,
            Err(_) => continue,
        };
        if let Some(found) = parse_srv_answer(&body) {
            return Some(found);
        }
    }
    None
}

/// 从 DoH JSON 响应里解析 SRV 记录（RFC 2782），按 priority 升序、weight 降序挑选。
pub(crate) fn parse_srv_answer(body: &Value) -> Option<(String, u16)> {
    let answers = body.get("Answer").and_then(|a| a.as_array())?;
    let mut records: Vec<(u16, u16, u16, String)> = Vec::new();
    for a in answers {
        if a.get("type").and_then(|t| t.as_i64()) != Some(33) {
            continue;
        }
        let Some(data) = a.get("data").and_then(|d| d.as_str()) else {
            continue;
        };
        let mut parts = data.split_whitespace();
        let (Some(prio), Some(weight), Some(port), Some(target)) =
            (parts.next(), parts.next(), parts.next(), parts.next())
        else {
            continue;
        };
        let (Ok(prio), Ok(weight), Ok(port)) =
            (prio.parse::<u16>(), weight.parse::<u16>(), port.parse::<u16>())
        else {
            continue;
        };
        let target = target.trim_end_matches('.').to_string();
        if port == 0 || target.is_empty() {
            continue;
        }
        records.push((prio, weight, port, target));
    }
    records.sort_by(|a, b| a.0.cmp(&b.0).then_with(|| b.1.cmp(&a.1)));
    records.into_iter().next().map(|(_, _, port, target)| (target, port))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_srv_record_by_priority_and_weight() {
        let body: Value = serde_json::json!({
            "Answer": [
                { "type": 1, "data": "1.2.3.4" },
                { "type": 33, "data": "20 10 25566 backup.example.com." },
                { "type": 33, "data": "10 5 25570 low.example.com." },
                { "type": 33, "data": "10 50 25571 high.example.com." },
                { "type": 33, "data": "5 0 0 zero-port.example.com." }
            ]
        });
        assert_eq!(
            parse_srv_answer(&body),
            Some(("high.example.com".to_string(), 25571))
        );
    }
}
