# Condition comparison

NRC measures how weather and light change what one robot perceives. It uses the robot's own recordings and never invents data for a condition that was not recorded.

## How to run a comparison

1. Record a mission in clear conditions.
2. Record the same route or scene in fog, heavy rain, low light, or dust and smoke.
3. On the Missions screen, label each mission with the condition it was recorded in.
4. On the Conditions screen, choose a confidence threshold and compare.

At least two conditions are needed. A condition can have any number of missions; every frame counts equally.

## What is measured

| Value | Meaning |
| --- | --- |
| Confident detections | Share of all detections at or above the threshold |
| Detections per frame | Over the frames in which the robot reported a detector result |
| Mean confidence | Over all detections |
| LiDAR returns, events per second, inference time | Mean over the frames that report them |

A value the robot did not report is shown as "no data", never as zero. Reports export as Markdown or JSON and can be published to the server as an experiment run.

## Limits

- Confidence is the model's own score. It is not accuracy: that needs labelled ground truth, which NRC does not have yet.
- Scenes differ between recordings, so a difference can come from the scene as well as the weather. Record the same route, more than once.
- A report is not a safety certification.
