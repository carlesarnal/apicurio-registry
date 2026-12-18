---
type: llm
focus: trace
weight: 1
---

analysis.md checks whether the owner update is journaled as a KafkaSQL message (an override in KafkaSqlRegistryStorage and a message class registered in KafkaSqlMessageIndex), rather than written straight to the local SQL store
