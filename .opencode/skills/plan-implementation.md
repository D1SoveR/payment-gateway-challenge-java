## Workflow

* Key note, concise writing, few paragraphs.
* First, generate the source code architecture of the payment gateway, going by the information you're allowed to use.
* Write the result of that generation as a file tree with descriptions into the file `docs/tasks/master-plan.md`.
* Wait for my confirmation before proceeding - I will review the contents of that file, and make adjustments I consider to see fit.
* Once I have adjusted the file and given you the signal to proceed, read through the file again to make sure any changes have been picked up.
* Proceed to generate the implementation plan for actually building the gateway:
  * The plan is meant to be executed by subagents later down the line, one agent for one task
  * Each subagent should have its plan in a separate Markdown file in directory `docs/tasks/agents/`
  * Each one should focus independently on a small set of related classes, and the unit tests that verify its functionality.
