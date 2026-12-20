from __future__ import annotations

import json
from pathlib import Path

import pytest
from PIL import Image

from annotate import OUTLINE, StepsError, annotate_flow, load_steps, main


def make_flow(root: Path, steps: list[dict], name="flow", size=(400, 300)) -> Path:
    flow = root / "flows" / name
    (flow / "raw").mkdir(parents=True)
    for step in steps:
        image = step.get("image")
        if isinstance(image, str) and image.endswith(".png") and "/" not in image:
            Image.new("RGB", size, (255, 255, 255)).save(flow / "raw" / image)
    (flow / "steps.json").write_text(json.dumps({"steps": steps}), encoding="utf-8")
    return flow


def step(image="01.png", action="click", highlights=None, **extra):
    return {"image": image, "action": action, "highlights": highlights if highlights is not None else [], **extra}


def test_annotate_flow_draws_the_outline_into_the_output_and_keeps_the_raw_image(tmp_path):
    flow = make_flow(tmp_path, [step(highlights=[{"x": 100, "y": 100, "width": 100, "height": 50}])])
    output = tmp_path / "out"
    assert annotate_flow(flow, output) == [output / "01.png"]
    with Image.open(output / "01.png") as out:
        assert out.size == (400, 300)
        assert out.getpixel((94, 125))[:3] == OUTLINE[:3]
        assert out.getpixel((150, 125)) != (255, 255, 255)
        assert out.getpixel((10, 10)) == (255, 255, 255)
    with Image.open(flow / "raw" / "01.png") as raw:
        assert raw.getpixel((150, 125)) == (255, 255, 255)
    assert not (flow / "01.png").exists()


def test_annotate_flow_writes_a_step_without_highlights_unchanged(tmp_path):
    flow = make_flow(tmp_path, [step(action="look")])
    annotate_flow(flow, tmp_path / "out")
    with Image.open(tmp_path / "out" / "01.png") as out:
        assert out.getpixel((200, 150)) == (255, 255, 255)


def test_annotate_flow_handles_several_steps_in_order(tmp_path):
    flow = make_flow(tmp_path, [step("01.png"), step("02.png", action="type", text="hello")])
    output = tmp_path / "out"
    assert annotate_flow(flow, output) == [output / "01.png", output / "02.png"]


def test_annotate_flow_removes_images_of_steps_no_longer_listed_and_keeps_other_files(tmp_path):
    flow = make_flow(tmp_path, [step("01.png")])
    output = tmp_path / "out"
    output.mkdir()
    Image.new("RGB", (10, 10)).save(output / "02.png")
    (output / "notes.txt").write_text("kept", encoding="utf-8")
    annotate_flow(flow, output)
    assert sorted(path.name for path in output.iterdir()) == ["01.png", "notes.txt"]


def test_annotate_flow_writes_nothing_when_a_step_is_invalid(tmp_path):
    flow = make_flow(tmp_path, [step("01.png"), step("02.png", highlights=[{"x": 390, "y": 10, "width": 20, "height": 10}])])
    output = tmp_path / "out"
    with pytest.raises(StepsError, match="goes past the 400x300 image"):
        annotate_flow(flow, output)
    assert not output.exists()


@pytest.mark.parametrize(
    ("steps", "message"),
    [
        ([], 'needs a non-empty "steps" list'),
        ([step(image="01.jpg")], '"image" must be the name of a raw image'),
        ([step(image="../01.png")], '"image" must be the name of a raw image'),
        ([step(image="first.png")], '"image" must be the name of a raw image'),
        ([step(image="01.png\n")], '"image" must be the name of a raw image'),
        ([step(), step()], "is used by more than one step"),
        ([step(action="drag")], '"action" must be one of'),
        ([step(action="type")], 'a "type" step needs the "text"'),
        ([step(highlights="box")], '"highlights" must be a list'),
        ([step(highlights=[{"x": 1, "y": 1, "width": 2}])], "integer x, y, width and height"),
        ([step(highlights=[{"x": True, "y": 1, "width": 2, "height": 2}])], "integer x, y, width and height"),
        ([step(highlights=["box"])], "integer x, y, width and height"),
        ([step(highlights=[{"x": -1, "y": 1, "width": 2, "height": 2}])], "negative position or an empty size"),
        ([step(highlights=[{"x": 1, "y": 1, "width": 0, "height": 2}])], "negative position or an empty size"),
    ],
)
def test_load_steps_refuses_invalid_steps(tmp_path, steps, message):
    flow = make_flow(tmp_path, steps)
    with pytest.raises(StepsError, match=message):
        load_steps(flow)


def test_load_steps_refuses_a_missing_or_broken_steps_file(tmp_path):
    with pytest.raises(StepsError, match="not found"):
        load_steps(tmp_path)
    (tmp_path / "steps.json").write_text("{", encoding="utf-8")
    with pytest.raises(StepsError, match="not valid JSON"):
        load_steps(tmp_path)
    (tmp_path / "steps.json").write_text('[{"image": "01.png"}]', encoding="utf-8")
    with pytest.raises(StepsError, match='needs a non-empty "steps" list'):
        load_steps(tmp_path)


def test_annotate_flow_refuses_a_raw_file_that_is_not_an_image(tmp_path):
    flow = make_flow(tmp_path, [step()])
    (flow / "raw" / "01.png").write_text("not an image", encoding="utf-8")
    with pytest.raises(StepsError, match="is not an image Pillow can read"):
        annotate_flow(flow, tmp_path / "out")


@pytest.mark.parametrize("name", ["../first", "/tmp/first", "first/../second", "First", "first_flow", ".hidden", "-first", "first\n"])
def test_main_refuses_a_flow_name_that_is_not_a_folder_name(tmp_path, capsys, name):
    make_flow(tmp_path, [step()], name="first")
    assert main([name], tmp_path / "flows", tmp_path / "out") == 1
    assert "is not a flow name" in capsys.readouterr().err
    assert not (tmp_path / "out").exists()


def test_annotate_flow_refuses_a_missing_raw_image(tmp_path):
    flow = make_flow(tmp_path, [step()])
    (flow / "raw" / "01.png").unlink()
    with pytest.raises(StepsError, match="not found"):
        annotate_flow(flow, tmp_path / "out")


def test_main_annotates_every_flow_or_the_named_ones(tmp_path, capsys):
    make_flow(tmp_path, [step()], name="first")
    make_flow(tmp_path, [step()], name="second")
    flows, output = tmp_path / "flows", tmp_path / "out"
    assert main([], flows, output) == 0
    assert (output / "first" / "01.png").is_file() and (output / "second" / "01.png").is_file()
    (output / "first" / "01.png").unlink()
    (output / "second" / "01.png").unlink()
    assert main(["second"], flows, output) == 0
    assert not (output / "first" / "01.png").exists() and (output / "second" / "01.png").is_file()
    capsys.readouterr()


def test_main_reports_errors(tmp_path, capsys):
    assert main([], tmp_path / "missing", tmp_path / "out") == 1
    assert "no flows" in capsys.readouterr().err
    make_flow(tmp_path, [step()], name="first")
    assert main(["other"], tmp_path / "flows", tmp_path / "out") == 1
    assert "is not a flow folder" in capsys.readouterr().err
