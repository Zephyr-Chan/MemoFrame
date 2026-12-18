"""Bounded ModelScope API probe. Token is read from the process environment, never saved."""
import argparse
import base64
import json
import os
from pathlib import Path
import re
import time
import urllib.request
import urllib.error

BASE = 'https://api-inference.modelscope.cn/v1'


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--model')
    parser.add_argument('--image', type=Path)
    parser.add_argument('--report', type=Path)
    args = parser.parse_args()
    token = os.environ.get('MODELSCOPE_API_KEY', '').strip()
    if not token:
        raise SystemExit('MODELSCOPE_API_KEY is not set')
    result = {'base_url': BASE, 'tested_at_utc': time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime())}

    def request(path, body=None):
        data = None if body is None else json.dumps(body).encode()
        req = urllib.request.Request(BASE + path, data=data, headers={
            'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json'})
        started = time.monotonic()
        try:
            with urllib.request.urlopen(req, timeout=40) as response:
                payload = json.load(response)
            return payload, round(time.monotonic() - started, 2)
        except urllib.error.HTTPError as exc:
            text = exc.read(2048).decode(errors='replace').replace(token, '[redacted]')
            text = re.sub(r'ms-[A-Za-z0-9-]+', '[redacted]', text)
            return {'http_status': exc.code, 'error_excerpt': text[:400]}, round(time.monotonic() - started, 2)
        except Exception as exc:
            return {'transport_error': type(exc).__name__}, round(time.monotonic() - started, 2)

    if args.model:
        if not args.image or not args.image.is_file():
            raise SystemExit('--image is required for a vision test')
        image_data = base64.b64encode(args.image.read_bytes()).decode()
        body = {'model': args.model, 'max_tokens': 600, 'temperature': 0.2, 'enable_thinking': False,
                'messages': [{'role': 'user', 'content': [
                    {'type': 'text', 'text': '你是摄影编辑。只根据可见内容，用中文返回一个JSON对象，字段为caption、title_candidates（最多3个）、composition_notes（最多2条）、cover_style（EDITORIAL/OVERLAY/PLATE之一）。不要编造地点、人物经历；居中构图不必然是问题。不要输出Markdown。'},
                    {'type': 'image_url', 'image_url': {'url': 'data:image/jpeg;base64,' + image_data}}]}]}
        payload, duration = request('/chat/completions', body)
        result.update(model=args.model, image_name=args.image.name, duration_seconds=duration)
        if 'choices' in payload:
            result['success'] = True
            result['content'] = payload['choices'][0]['message'].get('content', '')
            result['usage'] = payload.get('usage', {})
        else:
            result.update(success=False, error=payload)
    else:
        payload, duration = request('/models')
        if 'data' in payload:
            ids = [item.get('id', '') for item in payload['data']]
            result.update(success=True, model_count=len(ids), vision_candidates=[m for m in ids if any(
                part in m.lower() for part in ('-vl', 'vision', 'qwen3.5', 'internvl'))][:35])
        else:
            result.update(success=False, error=payload)
        result['duration_seconds'] = duration
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(result, ensure_ascii=False))


if __name__ == '__main__':
    main()
