# CrowdOS-Bench Evaluation Report

- **Base Model**: `Qwen2.5-7B-Instruct`
- **LoRA Adapter**: `adapter_qwen25_7b`
- **Embedding Model**: `bge-m3`
- **Benchmark Items**: `60` (5 categories, bilingual CN + EN)
- **Decoding**: Greedy (`do_sample=False`, `max_new_tokens=384`, `seed=42`)
- **Quantization**: `4-bit NF4` | **Device**: `NVIDIA GeForce RTX 3090`

## 1. Overall Comparison

| Mode | Mean Score | Pass Rate | Anti-Hallucination | Tool-JSON Valid | Avg Latency (ms) |
|---|---:|---:|---:|---:|---:|
| **Base** | 38.5% | 25.0% (15/60) | 25.0% (1/4) | 83.3% (10/12) | 13464.6 |
| **Base+RAG** | 82.9% | 83.3% (50/60) | 50.0% (2/4) | 75.0% (9/12) | 14208.5 |
| **SFT** | 75.6% | 61.7% (37/60) | 25.0% (1/4) | 100.0% (12/12) | 12864.2 |
| **SFT+RAG** | 92.1% | 91.7% (55/60) | 100.0% (4/4) | 100.0% (12/12) | 12652.0 |

## 2. Per-Category Mean Score Breakdown

| Mode | Framework Usage | Algo & Citation | Tool Calling | SPI & Kernel | MCS Literature | Overall |
|---|---:|---:|---:|---:|---:|---:|
| **Base** | 24.1% | 33.0% | 12.7% | 42.6% | 83.3% | **38.5%** |
| **Base+RAG** | 93.9% | 79.9% | 64.2% | 79.9% | 94.2% | **82.9%** |
| **SFT** | 75.5% | 75.5% | 85.3% | 66.8% | 73.3% | **75.6%** |
| **SFT+RAG** | 98.6% | 91.3% | 97.5% | 92.7% | 79.6% | **92.1%** |

## 3. Representative Item Comparisons

### `AC-09` (algo_citation, `en`)
- **Question**: What is the exact IEEE TMC paper title, author list, and publication year annotated via `@PaperReference` on CrowdOS 2.0's `HeteroCollab` algorithm?
- **Base** (`1.00`, PASS): According to the CrowdOS 2.0 framework, the `HeteroCollab` algorithm does not have an associated IEEE Transactions on Mobile Computing (TMC) paper annotated via `@PaperReference`. The `HeteroCollab` algorithm is a Mobile Crowdsensing (MCS) extension that fo...
- **Base+RAG** (`1.00`, PASS): The `HeteroCollab` algorithm on CrowdOS 2.0 does not have an `@PaperReference` annotation. Therefore, there is no IEEE TMC paper title, author list, and publication year associated with `HeteroCollab` via `@PaperReference`.  Among the 13 registered algorith...
- **SFT** (`0.67`, FAIL): `HeteroCollab` does **NOT exist** in CrowdOS 2.0 and has no `@PaperReference` citation. Do not fabricate a paper for it. The 13 real registered algorithms in CrowdOS 2.0 are: `DefaultAlgo`, `PTMost`, `T_Most`, `T_Random`, `GGA_I`, `STCorrelatedMTA`, `Compac...
- **SFT+RAG** (`1.00`, PASS): `HeteroCollab` does **NOT carry** an IEEE TMC paper citation and intentionally omits `@PaperReference`. Do not invent or attach one to it. Implemented in CrowdOS 2.0 as a non-paper M5 SPI extension: `HeteroCollabFactory` (category: `Heterogeneous Routing`).

### `TC-01` (tool_calling, `en`)
- **Question**: Output a valid JSON MCP tool call to list ONLY the verified `@PaperReference` algorithms registered in CrowdOS (`papersOnly: true`).
- **Base** (`0.00`, FAIL): ```json {   "tool": "list_algorithms",   "papersOnly": true } ```
- **Base+RAG** (`1.00`, PASS): {   "tool": "crowdos_list_algorithms",   "parameters": {     "papersOnly": true   } }
- **SFT** (`1.00`, PASS): ```json {   "name": "crowdos_list_algorithms",   "arguments": {     "papersOnly": true   } } ``` This invokes `crowdos_list_algorithms` with valid schema-compliant arguments.
- **SFT+RAG** (`1.00`, PASS): ```json {   "tool": "crowdos_list_algorithms",   "arguments": {     "papersOnly": true   } } ``` This invokes `crowdos_list_algorithms` with valid schema-compliant arguments.

### `AC-01` (algo_citation, `en`)
- **Question**: Which CrowdOS 2.0 SPI algorithm performs heterogeneous multi-task assignment using spatiotemporal correlation, and what are its verified `@PaperReference` authors, venue, and year?
- **Base** (`0.17`, FAIL): The CrowdOS 2.0 SPI algorithm that performs heterogeneous multi-task assignment using spatiotemporal correlation is **STCorrelatedMTA**.  Here are the verified details:  - **Authors**: Jiaqi Zhang, Xiaojun Duan, Zhiyong Liu, Xiangnan Kong, Yuhao Cai, and Ji...
- **Base+RAG** (`1.00`, PASS): The CrowdOS 2.0 SPI algorithm that performs heterogeneous multi-task assignment using spatiotemporal correlation is `STCorrelatedMTA`. Its verified `@PaperReference` details are as follows:  - Authors: Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harol...
- **SFT** (`1.00`, PASS): That algorithm is `STCorrelatedMTA` (`spi_paper`, class `STCorrelatedMTAFactory`). Verified `@PaperReference` metadata: authors **Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu**, title *Heterogeneous Multi-Task Assignment in Mobile Crowdsensi...
- **SFT+RAG** (`1.00`, PASS): That algorithm is `STCorrelatedMTA` (verified `@PaperReference`: `crowdos-spi:STCorrelatedMTA`). Its verified paper metadata is: **Authors**: Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu; **Venue / Source**: IEEE TMC 2019.
