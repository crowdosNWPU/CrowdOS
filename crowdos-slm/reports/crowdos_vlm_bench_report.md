# CrowdOS-VLM-Bench Multimodal Evaluation Report

- **Base Model**: `Qwen2-VL-7B-Instruct`
- **Items**: `24` held-out unseen CrowdOS UI screenshots, red-box crops & anti-hallucination probes
- **Seed**: `42` (greedy `do_sample=False`)

| Mode | Mean Score | Pass Rate | Anti-Hallucination | Full-Page | Red-Box | Crop Zoom | Avg Latency |
|---|---:|---:|---:|---:|---:|---:|---:|
| `base` | **63.2%** | 37.5% (9/24) | 50.0% | 73.3% | 45.0% | 83.3% | 15.20s |
| `base_rag` | **62.5%** | 37.5% (9/24) | 50.0% | 60.0% | 55.0% | 66.7% | 15.70s |
| `sft` | **90.3%** | 79.2% (19/24) | 100.0% | 93.3% | 85.0% | 83.3% | 17.27s |
| `sft_rag` | **83.3%** | 66.7% (16/24) | 100.0% | 80.0% | 80.0% | 66.7% | 20.08s |

## Plain-Language NL Task Dispatch & Worker Pre-Check Benchmark (`10` Held-Out Items)

| Mode | Mean Score | Pass Rate | Tool JSON Valid | Tool Name Acc | Arg Match | Non-Hallucination | Avg Latency |
|---|---:|---:|---:|---:|---:|---:|---:|
| `base` | **75.7%** | 40.0% (4/10) | 100.0% | 56.7% | 84.5% | 100.0% | 10.70s |
| `sft_rag` | **96.3%** | 100.0% (10/10) | 100.0% | 100.0% | 91.8% | 100.0% | 14.96s |

## Pure-Text `CrowdOS-Bench` (60-Item) Retention Check (`sft_rag`)

- **Mean Score**: **83.7%**
- **Pass Rate**: **83.3%** (`50/60`)
- **Anti-Hallucination**: **75.0%** (`3/4`)
- **Tool-JSON Valid**: **100.0%** (`12/12`)
- **Avg Latency**: `16.46s`

