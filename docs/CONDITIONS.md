# Condition comparison

NRC measures how weather and light change what one robot perceives. It uses the robot's own recordings and never invents data for a condition that was not recorded.

## How to run a comparison

1. Record a mission in clear conditions.
2. Record the same route or scene in fog, heavy rain, low light, or dust and smoke.
3. On the Missions screen, label each mission with the condition it was recorded in.
4. On the Conditions screen, choose a confidence threshold and compare.

To compare two versions of a model, name the model of each mission on the Missions screen. The report then shows what got better or worse.

At least two conditions are needed. A condition can have any number of missions; every frame counts equally.

## What is measured

| Value | Meaning |
| --- | --- |
| Confident detections | Share of all detections at or above the threshold |
| Detections per frame | Over the frames in which the robot reported a detector result |
| Mistakes per minute | What a person marked with **Missed it** and **False alarm**, or what `nrc-edge dataset` counted against labels, over the minutes that were checked |
| Mean confidence | Over all detections |
| LiDAR returns, events per second, inference time | Mean over the frames that report them |

A value the robot did not report is shown as "no data", never as zero. Reports export as Markdown or JSON and can be published to the server as an experiment run.

## Limits

- Confidence is the model's own score. It is not accuracy.
- Mistakes marked by a person are only those the person noticed. A mission that nobody checked shows "not checked", never zero. [Labelled datasets](DATASETS.md) count every mistake.
- Scenes differ between recordings, so a difference can come from the scene as well as the weather. Record the same route, more than once.
- A report is not a safety certification.
