# 能力成长接口端到端验收

```
PASS | 注册账号 | HTTP 201
PASS | 空数据总览返回零值 | count=0
PASS | 空数据雷达仍返回六维 | dims=6
PASS | 造出三场面试 | 弱→强→强
PASS | 总览场次=3 | count=3
PASS | 总览进步幅度为正 | delta=19, 20→39
PASS | 总览动量=稳步进步 | momentum=稳步进步
PASS | 等级分布有数据 | {"D":3}
PASS | 岗位分布有数据 | {"Java 后端开发工程师":3}
PASS | 雷达六维完整 | dims=6
PASS | 雷达含强弱项 | strong=comm,expr, weak=match
PASS | 雷达达标度封顶100 | ok
PASS | 雷达有画像建议 | 当前最需要补的是「岗位匹配度」；你的优势在「沟通应变、表达清晰度」，可作为答题主
PASS | 趋势返回三场 | points=3
PASS | 趋势六维序列 | series=6
PASS | 趋势斜率为正 | slope=9.5
PASS | limit 夹取生效 | points=3
PASS | 弱项接口返回 | tags=10, focus=6
PASS | 弱项有建议 | 优先补齐「专业准确度、岗位匹配度」，并按高频缺失考点复习。
PASS | 新账号看不到他人数据 | B.count=0
PASS | 能力成长页 JS 可访问 | HTTP 200
```

**结果：21 PASS / 0 FAIL**
