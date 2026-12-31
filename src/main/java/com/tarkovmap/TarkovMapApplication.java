package com.tarkovmap;

import com.tarkovmap.service.ScreenshotWatcher;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class TarkovMapApplication {

    public static void main(String[] args) {
        ConfigurableApplicationContext ctx = SpringApplication.run(TarkovMapApplication.class, args);
        // lazy-initialization 下显式触发，保证截图目录监听随服务启动
        ctx.getBean(ScreenshotWatcher.class);
    }
}
