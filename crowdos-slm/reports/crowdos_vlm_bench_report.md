# CrowdOS-VLM-Bench Multimodal Evaluation Report

- **Base Model**: `Qwen2-VL-7B-Instruct`
- **Items**: `22` held-out unseen CrowdOS UI screenshots, red-box crops & anti-hallucination probes
- **Seed**: `42` (greedy `do_sample=False`)

| Mode | Mean Score | Pass Rate | Anti-Hallucination | Full-Page | Red-Box | Crop Zoom | Avg Latency |
|---|---:|---:|---:|---:|---:|---:|---:|
| `base` | **51.5%** | 18.2% (4/22) | 25.0% | 58.3% | 38.9% | 50.0% | 14.16s |
| `base_rag` | **66.7%** | 40.9% (9/22) | 50.0% | 66.7% | 55.6% | 100.0% | 17.24s |
| `sft` | **85.6%** | 72.7% (16/22) | 100.0% | 83.3% | 72.2% | 100.0% | 14.61s |
| `sft_rag` | **90.1%** | 77.3% (17/22) | 100.0% | 83.3% | 83.3% | 100.0% | 19.47s |
## Pure-Text `CrowdOS-Bench` (60-Item) Retention Check (`sft_rag`)

- **Mean Score**: **83.8%**
- **Pass Rate**: **81.7%** (`49/60`)
- **Anti-Hallucination**: **75.0%** (`3/4`)
- **Tool-JSON Valid**: **100.0%** (`12/12`)
- **Avg Latency**: `15.64s`

